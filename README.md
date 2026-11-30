# PHONE AI PRO

Assistente de IA para Android, desenvolvido com Kotlin, Jetpack Compose e backend Python/FastAPI.

## Implementação
- App Android nativo.
- API FastAPI com adaptador server-side para provedor de chat compatível com OpenAI.
- Histórico local planejado/implementado com Room na branch de trabalho.
- Contexto recente da conversa enviado ao modelo.
- Chaves e credenciais permanecem no backend.

## Branch atual
A branch `feature/chat-history-room` reúne a implementação de múltiplas conversas, persistência local e contexto conversacional. Ainda não foi compilada nem testada, conforme solicitado; consulte o registro em [MASTER_PLAN.md](MASTER_PLAN.md).

## Backend
Configure `MODEL_API_KEY`, `MODEL_NAME` e `MODEL_BASE_URL` no ambiente do servidor. Sem essas variáveis, a API retorna erro explícito de modelo não configurado, sem simular respostas.

## Segurança
Consulte [docs/SECURITY.md](docs/SECURITY.md). Nunca coloque chaves de provedor dentro do APK.
