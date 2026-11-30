# Arquitetura

O app Android conversa com a API FastAPI. O backend valida as entradas e chama o provedor de IA configurado. As chaves dos provedores ficam no servidor; nunca são enviadas no APK.

## Fluxo de conversa
1. O usuário envia uma mensagem no app.
2. O Android salva a mensagem no banco Room local.
3. O cliente envia a mensagem atual e até 20 mensagens anteriores da mesma conversa.
4. FastAPI valida os papéis e limites do histórico.
5. O adaptador server-side encaminha o contexto ao provedor selecionado.
6. A resposta é salva localmente e exibida no histórico.

## Phone Use — arquitetura desejada
1. O usuário inicia uma tarefa e concede as permissões do Android conscientemente.
2. O agente consulta o pacote e o estado da tela.
3. A política financeira local é executada antes de qualquer captura ou envio de contexto.
4. Se a tela for financeira ou ambígua, a tarefa é bloqueada localmente; nenhum screenshot ou texto é enviado ao modelo.
5. Em telas permitidas, o agente fornece à IA uma representação limitada da tela e solicita uma ação estruturada.
6. O Android valida novamente o contexto e o alvo imediatamente antes da ação.
7. Ações sensíveis exigem confirmação explícita; o painel mostra o progresso e oferece Stop.
8. Após a ação, o agente relê a tela e verifica o resultado antes de continuar.

## Componentes
- Android: Kotlin, Jetpack Compose, Room, coroutines e OkHttp.
- Backend: Python, FastAPI, Pydantic Settings e HTTPX.
- Provedores planejados: Gemini e OpenRouter, selecionáveis.
- Deploy: Railway.
- CI: GitHub Actions.

## Persistência
Cada conversa tem um identificador próprio e mensagens associadas por chave estrangeira. A exclusão de uma conversa remove suas mensagens associadas pelo comportamento CASCADE do Room.

## Segurança
O backend aceita apenas mensagens de histórico com papel `user` ou `assistant`, limita o contexto enviado e mantém credenciais no servidor. A automação Android será opt-in e visível. O bloqueio financeiro será imposto no dispositivo e não poderá ser alterado pela IA ou pelo backend.

A classe `FinancialAppGuard` foi adicionada como política local inicial. Ela ainda precisa ser integrada antes de qualquer leitura/captura da tela, pedido de plano ou execução de ação. Até essa integração e validação, não se deve afirmar que o app já bloqueia operações financeiras.
