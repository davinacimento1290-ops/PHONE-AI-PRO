# Arquitetura

O app Android conversa com a API FastAPI. O backend valida as entradas e chama Gemini ou OpenRouter. As chaves dos provedores ficam no servidor; nunca são enviadas no APK.

## Fluxo de conversa
1. O usuário seleciona Gemini ou OpenRouter nas configurações.
2. O usuário configura a URL HTTPS da API hospedada.
3. O Android salva a mensagem localmente no Room.
4. O cliente envia a mensagem, até 20 mensagens anteriores e o provedor selecionado.
5. FastAPI valida papéis, limites e nome do provedor.
6. O adaptador server-side chama o provedor selecionado.
7. A resposta é salva localmente e exibida no histórico.

## Proteção financeira já implementada
- `FinancialAppGuard` verifica primeiro o ID do pacote e depois os textos visíveis, localmente.
- O `PhoneUseAccessibilityService` é opt-in, é ativado apenas pelas configurações oficiais do Android e apenas classifica/sinaliza telas; não realiza ações.
- Pacotes conhecidos de serviços financeiros são bloqueados antes de percorrer a árvore de acessibilidade.
- Telas com sinais financeiros, conteúdo vazio, leitura incompleta ou árvore truncada são classificadas como bloqueadas.
- O serviço não captura screenshots e não envia textos ou imagens de tela ao backend.
- O bloqueio não pode ser liberado por prompt, configuração remota ou resposta do modelo.

Esse serviço é um monitor de segurança, não o agente Phone Use. Ainda não existe executor de ações, captura de tela, painel flutuante, loop de ferramentas ou botão Stop.

## Phone Use — arquitetura de implementação futura
1. O usuário inicia uma tarefa e concede permissões oficiais do Android conscientemente.
2. Antes de ler uma tela, o agente identifica o pacote e consulta a política local.
3. Se o pacote for financeiro, encerra sem percorrer a tela.
4. Em outros pacotes, a árvore é inspecionada apenas localmente; tela ambígua ou leitura incompleta é bloqueada.
5. Somente telas permitidas poderão ser representadas de forma limitada para a IA.
6. O Android valida novamente pacote, tela e alvo imediatamente antes de cada ação.
7. Ações sensíveis exigem confirmação explícita; o painel mostra progresso e oferece Stop.
8. Após cada ação, o agente relê a tela e verifica o resultado antes de continuar.

## Componentes
- Android: Kotlin, Jetpack Compose, Room, coroutines e OkHttp.
- Backend: Python, FastAPI, Pydantic Settings e HTTPX.
- Provedores: Gemini e OpenRouter.
- Deploy planejado: Railway.
- CI: GitHub Actions.

## Persistência
Cada conversa tem um identificador próprio e mensagens associadas por chave estrangeira. A exclusão de uma conversa remove suas mensagens associadas pelo comportamento CASCADE do Room.

## Segurança
Não colocar chaves no APK, Git ou logs. Usar HTTPS em produção. Não contornar restrições do Android. A distribuição do serviço de acessibilidade precisa ser revisada conforme as regras atuais da loja escolhida.
