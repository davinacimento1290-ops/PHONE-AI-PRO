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
    if not settings.model_api_key:
        raise HTTPException(status_code=503, detail="A chave do OpenRouter não está configurada no servidor.")
    return {
        "Authorization": f"Bearer {settings.model_api_key}",
        "Content-Type": "application/json",
        "HTTP-Referer": settings.app_public_url,
        "X-Title": "PHONE AI PRO",
    }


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
    images and SSE streams while keeping MODEL_API_KEY exclusively on Railway.
    """
    try:
        payload = await request.json()
    except (json.JSONDecodeError, ValueError) as exc:
        raise HTTPException(status_code=400, detail="Corpo JSON inválido.") from exc

    if not isinstance(payload, dict):
        raise HTTPException(status_code=400, detail="O corpo da solicitação deve ser um objeto JSON.")

    model = payload.get("model") or settings.model_name
    if not isinstance(model, str) or not model.strip():
        raise HTTPException(status_code=503, detail="Nenhum modelo foi configurado no servidor.")
    payload["model"] = model.strip()

    messages = payload.get("messages")
    if not isinstance(messages, list) or not messages:
        raise HTTPException(status_code=422, detail="A solicitação precisa conter mensagens.")
    if len(json.dumps(payload, ensure_ascii=False)) > settings.max_request_chars:
        raise HTTPException(status_code=413, detail="Solicitação excede o limite permitido.")

    _apply_token_budget(payload)

    # Prioritize time-to-first-token for interactive phone-agent turns. Preserve any
    # explicit routing policy supplied by the client instead of overwriting it.
    provider = payload.get("provider")
    if not isinstance(provider, dict):
        provider = {}
        payload["provider"] = provider
    provider.setdefault("sort", "latency")

    # Qwen4 supports high reasoning effort. Use it for tool-driven device work,
    # where choosing the correct next action matters more than short chat replies.
    # Ordinary chat keeps the client's requested reasoning setting unchanged.
    tools = payload.get("tools")
    if (
        isinstance(tools, list)
        and tools
        and str(payload.get("model", "")).lower().startswith("qwen/qwen4-")
        and payload.get("reasoning_effort") in (None, "", "medium")
    ):
        payload["reasoning_effort"] = "high"

    headers = _openrouter_headers()
    client = httpx.AsyncClient(timeout=settings.request_timeout_seconds)
    try:
        upstream_request = client.build_request(
            "POST",
            f"{settings.model_base_url.rstrip('/')}/chat/completions",
            headers=headers,
            json=payload,
        )
        upstream = await client.send(upstream_request, stream=True)
    except httpx.TimeoutException as exc:
        await client.aclose()
        raise HTTPException(status_code=504, detail="Tempo limite do OpenRouter excedido.") from exc
    except httpx.HTTPError as exc:
        await client.aclose()
        raise HTTPException(status_code=502, detail="Falha de conexão com o OpenRouter.") from exc

    if upstream.is_error:
        raw = (await upstream.aread()).decode("utf-8", errors="replace")
        await upstream.aclose()
        await client.aclose()
        # Never return request headers or the server-side API key to the app.
        try:
            provider_error = json.loads(raw).get("error", {}).get("message", "")
        except (json.JSONDecodeError, AttributeError):
            provider_error = ""
        detail = str(provider_error)[:500] if provider_error else "O OpenRouter recusou a solicitação."
        raise HTTPException(status_code=502, detail=detail)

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
