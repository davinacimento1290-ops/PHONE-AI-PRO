# Arquitetura

O app Android conversa com a API FastAPI. O backend valida as entradas e chama o provedor de IA configurado. A chave do provedor nunca é enviada ao aplicativo.

## Fluxo de conversa
1. O usuário envia uma mensagem no app.
2. O Android salva a mensagem no banco Room local.
3. O cliente envia a mensagem atual e até 20 mensagens anteriores da mesma conversa.
4. FastAPI valida os papéis e limites do histórico.
5. O adaptador server-side encaminha o contexto ao endpoint de chat configurado.
6. A resposta é salva localmente e exibida no histórico.

## Componentes
- Android: Kotlin, Jetpack Compose, Room, coroutines e OkHttp.
- Backend: Python, FastAPI, Pydantic Settings e HTTPX.
- Deploy: Railway.
- CI: GitHub Actions com testes automatizados do backend.

## Persistência
Cada conversa tem um identificador próprio e mensagens associadas por chave estrangeira. A exclusão de uma conversa remove suas mensagens associadas pelo comportamento CASCADE do Room.

## Segurança
O backend aceita apenas mensagens de histórico com papel `user` ou `assistant`, limita o contexto enviado e mantém credenciais no servidor. A automação Android será isolada e sempre opt-in.
