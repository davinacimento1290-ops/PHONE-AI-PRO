import httpx
from .settings import settings


class ModelNotConfigured(RuntimeError):
    pass


async def generate_reply(message: str) -> str:
    providers = []
    if settings.groq_api_key:
        providers.append((
            "Groq", f"{settings.groq_base_url.rstrip('/')}/chat/completions",
            settings.groq_api_key, settings.groq_model,
        ))
    if settings.model_api_key and settings.model_name:
        providers.append((
            "OpenRouter", f"{settings.model_base_url.rstrip('/')}/chat/completions",
            settings.model_api_key, settings.model_name,
        ))
    if settings.gemini_api_key:
        providers.append((
            "Gemini", f"{settings.gemini_base_url.rstrip('/')}/chat/completions",
            settings.gemini_api_key, settings.gemini_model,
        ))
    if not providers:
        raise ModelNotConfigured("Configure GROQ_API_KEY, MODEL_API_KEY ou GEMINI_API_KEY no Railway.")

    payload = {
        "messages": [{"role": "user", "content": message}],
        "temperature": 0.7,
        "max_tokens": 1024,
    }
    errors = []
    async with httpx.AsyncClient(timeout=settings.request_timeout_seconds) as client:
        for provider_name, url, api_key, model in providers:
            provider_payload = dict(payload)
            provider_payload["model"] = model
            try:
                response = await client.post(
                    url,
                    headers={"Authorization": f"Bearer {api_key}", "Content-Type": "application/json"},
                    json=provider_payload,
                )
                response.raise_for_status()
                data = response.json()
                answer = data["choices"][0]["message"]["content"]
                if isinstance(answer, str) and answer.strip():
                    return answer.strip()
                errors.append(f"{provider_name}: resposta vazia")
            except (httpx.HTTPError, KeyError, IndexError, TypeError, ValueError) as exc:
                status = getattr(getattr(exc, "response", None), "status_code", None)
                errors.append(f"{provider_name}: falha" + (f" HTTP {status}" if status else ""))

    raise RuntimeError("Todos os provedores falharam. " + "; ".join(errors))
