# PHONE AI PRO — MASTER PLAN

## Princípios
- Android nativo, arquitetura modular e APIs reais.
- Sem botões decorativos, respostas simuladas ou funções falsas.
- Segredos exclusivamente no backend.
- Itens só são marcados como concluídos após implementação e verificação.
- A proteção financeira é local, fail-closed e não pode ser liberada pelo modelo ou backend.

## Fase 1 — Fundação
- [x] Android Kotlin + Jetpack Compose.
- [x] Backend FastAPI com endpoint de saúde e conversa.
- [x] Adaptadores server-side Gemini e OpenRouter.
- [x] Cliente Android envia histórico recente da conversa.
- [ ] Compilação e validação no aparelho da versão atual.

## Fase 2 — Chat
- [x] Persistência local Room e gerenciamento de conversas.
- [x] Envio das últimas 20 mensagens como contexto.
- [x] Entrada por voz em português e leitura TTS pt-BR.
- [ ] Estados completos de erro, repetição e cancelamento.
- [ ] Streaming de respostas, pesquisa e paginação do histórico.
- [ ] Memória persistente com consentimento, revisão e exclusão.

## Fase 3 — Phone Use / Agente Android
- [x] Endpoint de planejamento estruturado `POST /v1/agent/plan`.
- [x] Planejamento limitado a cinco etapas.
- [x] Lista fechada de ferramentas: `open_app`, `go_home`, `go_back`.
- [x] Validação do plano no servidor e novamente no cliente Android.
- [x] Catálogo local de aplicativos lançáveis, sem permissão ampla QUERY_ALL_PACKAGES.
- [x] Filtro de pacotes financeiros antes de abrir apps.
- [x] Prévia do plano e confirmação explícita antes da execução.
- [x] Executor inicial para abrir apps e navegar para Home/Back.
- [x] Serviço flutuante em primeiro plano com estado da etapa e botão Parar.
- [x] Estado de cancelamento consultado entre etapas.
- [ ] Toques, digitação e rolagem em elementos comuns.
- [ ] Planejamento com estado da tela e confirmação individual de ações sensíveis.
- [ ] Retomada de tarefas após morte do processo ou reinicialização.
- [ ] Progresso com resultado verificado após cada etapa.

## Fase 4 — Segurança e privacidade
- [x] Política Kotlin local para detectar pacotes e textos financeiros.
- [x] Inspeção local da árvore de acessibilidade com limite de nós e tamanho.
- [x] Bloqueio fail-closed quando a tela não pode ser verificada.
- [x] Back/Home só executados após inspeção local completa.
- [x] Conteúdo de tela não é enviado ao backend pelo agente.
- [ ] Testes automatizados da política financeira e do executor.
- [ ] Revisão de segurança específica para Xiaomi HyperOS.
- [ ] Auditoria de privacidade e logs sem conteúdo de tela, valores ou credenciais.

## Fase 5 — Qualidade e lançamento
- [ ] Executar testes backend no CI.
- [ ] Compilar APK Android no CI.
- [ ] Testar instalação, permissões, overlay e execução em aparelho real.
- [ ] Revisar regras atuais da Google Play para Accessibility API e serviços em primeiro plano.
- [ ] Política de privacidade e checklist de publicação.

## Estado atual
As mudanças desta etapa foram enviadas à branch `feature/chat-history-room`. O agente agora recebe um plano estruturado da IA, mostra as etapas para aprovação e executa somente abertura de aplicativos não financeiros e navegação Back/Home. A navegação Back/Home depende do serviço de Acessibilidade estar ativado e de a tela atual passar na inspeção local. O overlay informa a etapa e o botão Parar grava um pedido de cancelamento consultado entre ações.

Ainda não é um agente geral: não toca em botões de aplicativos, não digita, não rola telas, não faz compras, pagamentos, envio de mensagens, exclusões, publicações nem altera configurações sensíveis. Essas ações permanecem fora da lista permitida. Build e testes desta revisão ainda precisam ser confirmados.
