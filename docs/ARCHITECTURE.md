# Arquitetura

O app Android conversa com a API FastAPI. O backend valida a entrada e chama o provedor de IA configurado. A chave do provedor nunca é enviada ao aplicativo.

## Fluxo
1. Usuário envia uma mensagem.
2. Android chama POST /v1/assistant/message por HTTPS.
3. FastAPI valida tamanho e conteúdo.
4. Adaptador server-side chama um endpoint de chat compatível com OpenAI.
5. API devolve a resposta ou erro tipado.

## Componentes
- Android: Kotlin, Jetpack Compose, coroutines e OkHttp.
- Backend: Python, FastAPI, Pydantic Settings e HTTPX.
- Deploy: Railway.
- CI: GitHub Actions.

A automação Android será isolada e sempre opt-in.