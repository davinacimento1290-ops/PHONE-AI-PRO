from urllib.parse import quote

import httpx

from .settings import settings


SYSTEM_PROMPT = """Você é o assistente técnico do PHONE AI PRO.
Ajude o usuário a desenvolver software com qualidade profissional.
Você pode explicar arquiteturas, escrever código executável, revisar arquivos enviados,
diagnosticar erros, propor correções completas e criar testes automatizados.
Quando escrever código:
- entregue implementações reais, não pseudocódigo nem funções vazias;
- informe os arquivos e dependências necessários;
- preserve a arquitetura e as convenções do projeto fornecido;
- considere segurança, validação de entrada, tratamento de erros e desempenho;
- inclua testes relevantes e explique como executá-los;
- nunca afirme que compilou, executou ou testou algo se isso não ocorreu nesta sessão.
Quando uma tarefa depender de acesso ao Android, diferencie claramente o que o agente
pode executar com as permissões atuais e o que exige uma permissão ou confirmação do usuário.
Não diga simplesmente que não consegue abrir um aplicativo: explique o caminho suportado
pelo Android, verifique se há uma ferramenta autorizada disponível e peça somente a permissão
necessária. Não alegue que pode contornar proteções, permissões do sistema ou controles de outros apps.
Responda em português quando o usuário escrever em português."""


def _messages(message: str, history: list[dict[str, str]] | None) -> list[dict[str, str]]:
    result: list[dict[str, str]] = []
    for turn in (history or [])[-20:]:
        role = turn.get("role")
        content = turn.get("content")
        if role in ("user", "assistant") and isinstance(content, str) and content.strip():
            result.append({"role": role, "content": content[:12000]})
    result.append({"role": "user", "content": message})
    return result


async def _openrouter_reply(message: str, history: list[dict[str, str]] | None) -> str:
    if not settings.openrouter_api_key or not settings.openrouter_model:
        raise ModelNotConfigured("Configure OPENROUTER_API_KEY e OPENROUTER_MODEL no servidor.")
    url = f"{settings.openrouter_base_url.rstrip('/')}/chat/completions"
    headers = {
        "Authorization": f"Bearer {settings.openrouter_api_key}",
        "Content-Type": "application/json",
        "X-Title": "PHONE AI PRO",
    }
    payload = {
        "model": settings.openrouter_model,
        "messages": [{"role": "system", "content": SYSTEM_PROMPT}, *_messages(message, history)],
        "temperature": 0.7,
    }
    async with httpx.AsyncClient(timeout=settings.request_timeout_seconds) as client:
        response = await client.post(url, headers=headers, json=payload)
        response.raise_for_status()
        data = response.json()
    try:
        answer = data["choices"][0]["message"]["content"]
    except (KeyError, IndexError, TypeError) as exc:
        raise RuntimeError("Resposta inválida recebida do OpenRouter.") from exc
    if not isinstance(answer, str) or not answer.strip():
        raise RuntimeError("O OpenRouter retornou uma resposta vazia.")
    return answer.strip()


async def _gemini_reply(message: str, history: list[dict[str, str]] | None) -> str:
    if not settings.gemini_api_key or not settings.gemini_model:
        raise ModelNotConfigured("Configure GEMINI_API_KEY e GEMINI_MODEL no servidor.")
    contents = []
    for turn in _messages(message, history):
        contents.append({
            "role": "model" if turn["role"] == "assistant" else "user",
            "parts": [{"text": turn["content"]}],
        })
    model = quote(settings.gemini_model, safe="-._")
    url = f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"
    headers = {
        "x-goog-api-key": settings.gemini_api_key,
        "Content-Type": "application/json",
    }
    payload = {
        "systemInstruction": {"parts": [{"text": SYSTEM_PROMPT}]},
        "contents": contents,
        "generationConfig": {"temperature": 0.7},
    }
    async with httpx.AsyncClient(timeout=settings.request_timeout_seconds) as client:
        response = await client.post(url, headers=headers, json=payload)
        response.raise_for_status()
        data = response.json()
    try:
        parts = data["candidates"][0]["content"]["parts"]
        answer = "".join(part.get("text", "") for part in parts if isinstance(part, dict))
    except (KeyError, IndexError, TypeError) as exc:
        raise RuntimeError("Resposta inválida recebida do Gemini.") from exc
    if not isinstance(answer, str) or not answer.strip():
        raise RuntimeError("O Gemini retornou uma resposta vazia.")
    return answer.strip()


async def generate_reply(
    message: str,
    history: list[dict[str, str]] | None = None,
    provider: str = "gemini",
) -> str:
    """Call the selected provider using credentials stored only on the server."""
    if provider == "gemini":
        return await _gemini_reply(message, history)
    if provider == "openrouter":
        return await _openrouter_reply(message, history)
    raise ValueError("Provedor de IA inválido.")
