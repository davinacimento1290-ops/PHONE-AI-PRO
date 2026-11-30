import httpx
from .settings import settings

class ModelNotConfigured(RuntimeError):
    pass

async def generate_reply(message: str, history: list[dict[str, str]] | None = None) -> str:
    """Generate a response using the configured server-side chat model."""
    if not settings.model_api_key or not settings.model_name:
        raise ModelNotConfigured("O provedor de IA ainda não foi configurado no servidor.")

    messages = []
    for turn in (history or [])[-20:]:
        role = turn.get("role")
        content = turn.get("content")
        if role in ("user", "assistant") and isinstance(content, str) and content.strip():
            messages.append({"role": role, "content": content[:12000]})
    messages.append({"role": "user", "content": message})

    url = f"{settings.model_base_url.rstrip('/')}/chat/completions"
    headers = {"Authorization": f"Bearer {settings.model_api_key}"}
    payload = {"model": settings.model_name, "messages": messages, "temperature": 0.7}

    async with httpx.AsyncClient(timeout=settings.request_timeout_seconds) as client:
        response = await client.post(url, headers=headers, json=payload)
        response.raise_for_status()
        data = response.json()
    try:
        answer = data["choices"][0]["message"]["content"]
    except (KeyError, IndexError, TypeError) as exc:
        raise RuntimeError("Resposta inválida recebida do provedor de IA.") from exc
    if not isinstance(answer, str) or not answer.strip():
        raise RuntimeError("O provedor retornou uma resposta vazia.")
    return answer.strip()
