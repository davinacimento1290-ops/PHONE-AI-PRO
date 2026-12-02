# PHONE AI PRO

Assistente Android nativo em Kotlin + Jetpack Compose, com histórico local Room e backend FastAPI.

## Estado atual da branch
- Chat com múltiplas conversas e histórico local.
- Seleção entre Gemini e OpenRouter.
- Adaptadores de provedor executados somente no backend.
- Monitor local de segurança financeira via AccessibilityService opt-in. Ele classifica e sinaliza telas financeiras ou não verificáveis; ainda não controla aplicativos.
- O agente autônomo Phone Use, bloqueio financeiro conectado ao executor, painel flutuante, captura de tela e botão Stop ainda não estão implementados.

## Configuração do backend
Defina no Railway:
- `GEMINI_API_KEY` e `GEMINI_MODEL` (padrão: `gemini-2.5-flash`)
- `OPENROUTER_API_KEY` e `OPENROUTER_MODEL` (padrão: `openai/gpt-4o-mini`)
- Opcional: `OPENROUTER_BASE_URL`, `REQUEST_TIMEOUT_SECONDS`, `MAX_MESSAGE_CHARS`

Não coloque chaves no APK nem no repositório.

## Configuração no app
Abra Config, escolha Gemini ou OpenRouter e informe a URL HTTPS pública do backend. O app salva essas preferências localmente.

## Segurança
O monitor de proteção financeira precisa ser ativado manualmente nas configurações oficiais de acessibilidade do Android. O Android/Redmi pode impor restrições adicionais a serviços de acessibilidade. O app não tenta contornar essas proteções.

Consulte [MASTER_PLAN.md](MASTER_PLAN.md), [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) e [docs/FINANCIAL_APP_PROTECTION.md](docs/FINANCIAL_APP_PROTECTION.md).

## Validação
Nenhuma compilação ou teste foi executado nesta branch nesta etapa. O código ainda precisa passar por CI e validação em dispositivo antes de ser considerado pronto para lançamento.
