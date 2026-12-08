import json

import httpx
from fastapi import FastAPI, HTTPException, Request
from fastapi.responses import Response, StreamingResponse
from pydantic import BaseModel, Field

from .model_adapter import generate_reply, ModelNotConfigured
from .settings import settings

app = FastAPI(title="PHONE AI PRO API", version="0.2.0")


class MessageRequest(BaseModel):
    message: str = Field(min_length=1)


class MessageResponse(BaseModel):
    reply: str


@app.get("/health")
async def health():
    return {"status": "ok", "service": "phone-ai-pro-api"}


def _openrouter_headers() -> dict[str, str]:
    return {
        "Authorization": f"Bearer {settings.model_api_key}",
        "Content-Type": "application/json",
        "HTTP-Referer": settings.app_public_url,
        "X-Title": "PHONE AI PRO",
    }


def _groq_headers() -> dict[str, str]:
    return {
        "Authorization": f"Bearer {settings.groq_api_key}",
        "Content-Type": "application/json",
    }


def _contains_image_payload(messages: list) -> bool:
    """Avoid sending screenshots/images to a text-only Groq model."""
    try:
        serialized = json.dumps(messages, ensure_ascii=False).lower()
    except (TypeError, ValueError):
        return True
    return '"image_url"' in serialized or '"input_image"' in serialized


def _compact_schema(value):
    """Remove verbose documentation from OpenAI tool schemas without changing their contract."""
    if isinstance(value, list):
        return [_compact_schema(item) for item in value]
    if not isinstance(value, dict):
        return value
    # Descriptions/examples are documentation, not executable schema. Removing
    # them saves substantial prompt tokens while preserving names, types,
    # required fields, enums and parameter structure.
    return {
        key: _compact_schema(item)
        for key, item in value.items()
        if key not in {"description", "title", "examples", "example", "default"}
    }


def _prepare_groq_payload(payload: dict) -> dict | None:
    """Fit Groq requests by compacting tool documentation before trimming history."""
    candidate = dict(payload)
    messages = candidate.get("messages")
    if not isinstance(messages, list) or not messages:
        return None

    # GPT-OSS 120B free-tier TPM budget: reserve headroom for output and
    # tokenizer-estimation error. Tool descriptions are the first thing removed.
    candidate.pop("max_tokens", None)
    candidate["max_completion_tokens"] = 768
    budget_chars = 16500

    if isinstance(candidate.get("tools"), list):
        candidate["tools"] = _compact_schema(candidate["tools"])
    if isinstance(candidate.get("tool_choice"), dict):
        candidate["tool_choice"] = _compact_schema(candidate["tool_choice"])

    system_messages = [
        item for item in messages
        if isinstance(item, dict) and item.get("role") in {"system", "developer"}
    ]
    history = [
        item for item in messages
        if not (isinstance(item, dict) and item.get("role") in {"system", "developer"})
    ]

    def fits(items: list) -> bool:
        candidate["messages"] = system_messages + items
        try:
            serialized = json.dumps(candidate, ensure_ascii=False, separators=(",", ":"))
            estimated_tokens = len(serialized) / 2.7
        except (TypeError, ValueError):
            return False
        return estimated_tokens <= budget_chars / 2.7

    # Keep the newest turns. This is performed only after tool-schema
    # compaction, so function names and parameter contracts remain available.
    kept = list(history)
    while kept and not fits(kept):
        kept.pop(0)

    if not fits(kept):
        return None

    candidate["messages"] = system_messages + kept
    return candidate


def _gemini_headers() -> dict[str, str]:
    # This backend calls Google's OpenAI-compatible endpoint (/v1beta/openai).
    # That endpoint requires Authorization: Bearer, including for AQ-format
    # Gemini API keys. The x-goog-api-key header is for native generateContent.
    return {
        "Authorization": f"Bearer {settings.gemini_api_key}",
        "Content-Type": "application/json",
    }


def _gemini_fallback_allowed(status_code: int) -> bool:
    # Switch providers for exhausted credits/quotas, auth failures, and upstream outages.
    return status_code in {401, 402, 403, 408, 429, 500, 502, 503, 504}


def _provider_error(raw: str, fallback: str) -> str:
    """Extract provider errors without hiding nonstandard Google error bodies."""
    try:
        data = json.loads(raw)
        error = data.get("error", {})
        if isinstance(error, dict):
            message = error.get("message")
            status = error.get("status")
            code = error.get("code")
            if message:
                return str(message)[:700]
            if status or code:
                return f"{status or 'Erro do provedor'} (HTTP {code})"[:700]
        elif isinstance(error, str) and error.strip():
            return error.strip()[:700]
        detail = data.get("message") or data.get("detail") or data.get("error_description")
        if detail:
            return str(detail)[:700]
        compact = json.dumps(data, ensure_ascii=False)
        return compact[:700] if compact else fallback
    except (json.JSONDecodeError, AttributeError, TypeError):
        text = raw.strip()
        return text[:700] if text else fallback

def _apply_token_budget(payload: dict) -> None:
    """Cap output tokens so OpenRouter Auto cannot assume an unaffordable 65k output."""
    budget = max(256, min(int(settings.openrouter_max_tokens), 4096))
    requested = payload.get("max_tokens")
    if isinstance(requested, int) and not isinstance(requested, bool) and requested > 0:
        payload["max_tokens"] = min(requested, budget)
    else:
        payload["max_tokens"] = budget

    # Newer OpenAI-compatible clients may use this field instead.
    requested_completion = payload.get("max_completion_tokens")
    if isinstance(requested_completion, int) and not isinstance(requested_completion, bool) and requested_completion > 0:
        payload["max_completion_tokens"] = min(requested_completion, budget)


@app.get("/v1/models")
async def openrouter_models():
    """Expose OpenRouter's model catalogue without exposing the server-side API key."""
    headers = _openrouter_headers()
    try:
        async with httpx.AsyncClient(timeout=settings.request_timeout_seconds) as client:
            response = await client.get(f"{settings.model_base_url.rstrip('/')}/models", headers=headers)
            response.raise_for_status()
            return response.json()
    except httpx.TimeoutException as exc:
        raise HTTPException(status_code=504, detail="Tempo limite ao consultar os modelos.") from exc
    except httpx.HTTPStatusError as exc:
        raise HTTPException(status_code=502, detail="O OpenRouter não conseguiu listar os modelos.") from exc
    except httpx.HTTPError as exc:
        raise HTTPException(status_code=502, detail="Falha de conexão com o OpenRouter.") from exc


@app.post("/v1/chat/completions")
async def openrouter_chat_completions(request: Request):
    """
    OpenAI-compatible proxy for the Android agent. It forwards messages, tool calls,
    images and SSE streams while keeping provider keys exclusively on Railway.
    """
    try:
        payload = await request.json()
    except (json.JSONDecodeError, ValueError) as exc:
        raise HTTPException(status_code=400, detail="Corpo JSON inválido.") from exc

    if not isinstance(payload, dict):
        raise HTTPException(status_code=400, detail="O corpo da solicitação deve ser um objeto JSON.")

    # Keep the KELTA chat route on OpenRouter free router, regardless of stale client model IDs.
    model = "openrouter/free"
    if not isinstance(model, str) or not model.strip():
        raise HTTPException(status_code=503, detail="Nenhum modelo foi configurado no servidor.")
    payload["model"] = model.strip()

    messages = payload.get("messages")
    if not isinstance(messages, list) or not messages:
        raise HTTPException(status_code=422, detail="A solicitação precisa conter mensagens.")
    if len(json.dumps(payload, ensure_ascii=False)) > settings.max_request_chars:
        raise HTTPException(status_code=413, detail="Solicitação excede o limite permitido.")

    _apply_token_budget(payload)

    provider = payload.get("provider")
    if not isinstance(provider, dict):
        provider = {}
        payload["provider"] = provider
    provider.setdefault("sort", "latency")

    tools = payload.get("tools")
    if (
        isinstance(tools, list)
        and tools
        and str(payload.get("model", "")).lower().startswith("qwen/qwen4-")
        and payload.get("reasoning_effort") in (None, "", "medium")
    ):
        payload["reasoning_effort"] = "high"

    client = httpx.AsyncClient(timeout=settings.request_timeout_seconds)
    upstream = None
    groq_failure_status = None
    groq_failure_detail = "Groq indisponível."
    openrouter_failure_status = None
    openrouter_failure_detail = "OpenRouter indisponível."

    # Groq first for text/tool requests. Image-bearing requests skip this
    # text-only model and retain the OpenRouter/Gemini vision-capable path.
    if settings.groq_api_key and not _contains_image_payload(messages):
        try:
            groq_payload = dict(payload)
            groq_payload["model"] = settings.groq_model
            groq_payload.pop("provider", None)
            groq_payload.pop("reasoning_effort", None)
            groq_payload = _prepare_groq_payload(groq_payload)
            if groq_payload is None:
                groq_failure_status = 413
                groq_failure_detail = (
                    "O contexto e as ferramentas excedem o orçamento seguro da Groq; "
                    "o histórico antigo foi considerado, mas não coube no limite."
                )
            else:
                groq_request = client.build_request(
                    "POST",
                    f"{settings.groq_base_url.rstrip('/')}/chat/completions",
                    headers=_groq_headers(),
                    json=groq_payload,
                )
                upstream = await client.send(groq_request, stream=True)
                if upstream.is_error:
                    groq_failure_status = upstream.status_code
                    raw = (await upstream.aread()).decode("utf-8", errors="replace")
                    groq_failure_detail = _provider_error(raw, groq_failure_detail)
                    await upstream.aclose()
                    upstream = None
        except httpx.TimeoutException:
            groq_failure_status = 504
            groq_failure_detail = "Tempo limite do Groq excedido."
        except httpx.HTTPError:
            groq_failure_status = 502
            groq_failure_detail = "Falha de conexão com o Groq."

    if upstream is None and settings.model_api_key:
        try:
            upstream_request = client.build_request(
                "POST",
                f"{settings.model_base_url.rstrip('/')}/chat/completions",
                headers=_openrouter_headers(),
                json=payload,
            )
            upstream = await client.send(upstream_request, stream=True)
            if upstream.is_error:
                openrouter_failure_status = upstream.status_code
                raw = (await upstream.aread()).decode("utf-8", errors="replace")
                openrouter_failure_detail = _provider_error(raw, openrouter_failure_detail)
                await upstream.aclose()
                upstream = None
        except httpx.TimeoutException:
            openrouter_failure_status = 504
            openrouter_failure_detail = "Tempo limite do OpenRouter excedido."
        except httpx.HTTPError:
            openrouter_failure_status = 502
            openrouter_failure_detail = "Falha de conexão com o OpenRouter."

    should_use_gemini = (
        settings.gemini_api_key
        and upstream is None
        and (
            (not settings.model_api_key and not settings.groq_api_key)
            or (openrouter_failure_status is not None and _gemini_fallback_allowed(openrouter_failure_status))
            or (groq_failure_status is not None and _gemini_fallback_allowed(groq_failure_status) and not settings.model_api_key)
        )
    )

    if upstream is None and should_use_gemini:
        gemini_payload = dict(payload)
        gemini_payload["model"] = settings.gemini_model
        gemini_payload.pop("provider", None)
        gemini_payload.pop("reasoning_effort", None)
        try:
            gemini_request = client.build_request(
                "POST",
                f"{settings.gemini_base_url.rstrip('/')}/chat/completions",
                headers=_gemini_headers(),
                json=gemini_payload,
            )
            upstream = await client.send(gemini_request, stream=True)
        except httpx.TimeoutException as exc:
            await client.aclose()
            raise HTTPException(status_code=504, detail="Tempo limite do Gemini excedido.") from exc
        except httpx.HTTPError as exc:
            await client.aclose()
            raise HTTPException(status_code=502, detail="Falha de conexão com o Gemini.") from exc

        if upstream.is_error:
            gemini_status = upstream.status_code
            raw = (await upstream.aread()).decode("utf-8", errors="replace")
            gemini_detail = _provider_error(
                raw, f"O Gemini recusou a solicitação (HTTP {gemini_status})."
            )
            await upstream.aclose()
            await client.aclose()

            # Do not leak Google's quota error as if it were the primary failure.
            # OpenRouter remains the preferred provider; Gemini is only a fallback.
            if gemini_status == 429:
                primary_detail = (
                    f"Groq: {groq_failure_detail[:180]}; OpenRouter: {openrouter_failure_detail[:180]}"
                    if openrouter_failure_status is not None
                    else f"Groq: {groq_failure_detail[:300]}"
                )
                raise HTTPException(
                    status_code=503,
                    detail=(
                        "O OpenRouter não conseguiu atender esta solicitação e o "
                        "Gemini também está sem cota disponível. "
                        f"Detalhe do OpenRouter: {primary_detail[:300]}"
                    ),
                )
            raise HTTPException(
                status_code=502,
                detail=f"Falha no provedor alternativo Gemini: {gemini_detail}",
            )

    if upstream is None:
        await client.aclose()
        if openrouter_failure_status is not None:
            raise HTTPException(status_code=502, detail=openrouter_failure_detail)
        raise HTTPException(
            status_code=503,
            detail=(
                "Nenhum provedor de IA conseguiu atender. "
                f"Groq: {groq_failure_detail[:220]} | OpenRouter: {openrouter_failure_detail[:220]}"
            ),
        )

    media_type = upstream.headers.get("content-type", "application/json")
    if not payload.get("stream", False):
        content = await upstream.aread()
        status = upstream.status_code
        await upstream.aclose()
        await client.aclose()
        return Response(content=content, status_code=status, media_type=media_type.split(";")[0])

    async def stream_body():
        try:
            async for chunk in upstream.aiter_raw():
                yield chunk
        finally:
            await upstream.aclose()
            await client.aclose()

    return StreamingResponse(
        stream_body(),
        status_code=upstream.status_code,
        media_type=media_type.split(";")[0],
        headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"},
    )


@app.post("/v1/assistant/message", response_model=MessageResponse)
async def assistant_message(body: MessageRequest):
    message = body.message.strip()
    if not message:
        raise HTTPException(status_code=422, detail="A mensagem não pode estar vazia.")
    if len(message) > settings.max_message_chars:
        raise HTTPException(status_code=413, detail="Mensagem excede o limite permitido.")
    try:
        return MessageResponse(reply=await generate_reply(message))
    except ModelNotConfigured as exc:
        raise HTTPException(status_code=503, detail=str(exc))
    except httpx.TimeoutException:
        raise HTTPException(status_code=504, detail="Tempo limite do provedor de IA excedido.")
    except httpx.HTTPStatusError as exc:
        raise HTTPException(status_code=502, detail="O provedor de IA não conseguiu processar a solicitação.") from exc
    except httpx.HTTPError as exc:
        raise HTTPException(status_code=502, detail="Falha de conexão com o OpenRouter.") from exc
    except RuntimeError as exc:
        raise HTTPException(status_code=502, detail=str(exc))
