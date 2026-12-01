# PHONE AI PRO — MASTER PLAN

## Princípios
- Android nativo, arquitetura modular e APIs reais.
- Sem botões decorativos, respostas simuladas ou funções falsas.
- Segredos exclusivamente no backend.
- Itens só são marcados como concluídos após implementação e verificação.
- O bloqueio financeiro é local, obrigatório e não pode ser liberado pelo modelo ou backend.

## Fase 1 — Fundação
- [x] Estrutura Android Kotlin + Jetpack Compose.
- [x] Backend FastAPI com endpoint de saúde e conversa.
- [x] Adaptadores server-side separados para Gemini e OpenRouter.
- [x] API valida e encaminha a seleção do provedor.
- [x] Cliente Android permite selecionar provedor e configurar URL HTTPS da API.
- [ ] Executar testes automatizados do backend no CI.
- [ ] Compilar APK e validar instalação em dispositivo.
- [ ] Publicar backend e configurar as chaves no Railway.

## Fase 2 — Chat avançado
- [x] Persistência local de conversas e mensagens com Room (aguardando validação).
- [x] Criar, alternar, renomear e excluir conversas (aguardando validação).
- [x] Enviar contexto recente da conversa para a IA (aguardando validação).
- [ ] Estados completos de erro, repetição e cancelamento.\n- [x] Entrada por voz em português (SpeechRecognizer com permissão em tempo de execução).\n- [x] Leitura de respostas em voz alta (TextToSpeech pt-BR).
- [ ] Streaming de respostas.
- [ ] Paginação e pesquisa do histórico.

## Fase 3 — Voz e memória\n- [x] Entrada por voz com permissão explícita do microfone.\n- [x] Leitura de respostas com TextToSpeech local.\n- [ ] Memória persistente com consentimento, visualização, edição e exclusão; permanece pendente até integração completa com o chat.\n\n## Fase 4 — Agente Phone Use
- [ ] Planejamento multi-etapas pela IA com ferramentas estruturadas e limite de passos.\n- [x] Interpretador local inicial para comandos explícitos de abrir app e ir à tela inicial (não é planejamento por IA).\n- [x] Catálogo de apps lançáveis com filtro inicial de pacotes financeiros.
- [ ] Leitura de árvore de acessibilidade para tarefas permitidas.
- [ ] Captura de tela com consentimento explícito e bloqueio financeiro antes da captura.
- [ ] Verificação da tela e do alvo imediatamente antes de cada ação.
- [x] Painel flutuante inicial com status e botão para fechar o assistente.\n- [ ] Painel flutuante com progresso real por etapa e botão Stop ligado ao executor.
- [ ] Confirmação explícita de ações sensíveis.
- [ ] Verificação do resultado após cada ação.
- [ ] Bloquear telas protegidas ou de classificação ambígua; nunca tentar contornar controles do Android.

## Fase 5 — Segurança e privacidade
- [x] Política Kotlin local para detectar pacotes e textos financeiros.
- [x] Serviço Android de acessibilidade que classifica localmente e sinaliza telas financeiras ou não verificáveis; não executa ações nem envia conteúdo ao servidor.
- [x] Divulgação no app e atalho para as configurações oficiais de acessibilidade do Android.
- [x] Testes unitários da política financeira escritos (ainda não executados).
- [ ] Integrar a política em todos os pontos do futuro loop de agente, antes de qualquer captura, pedido de plano e execução.
- [ ] Lista local de apps bloqueados, sem sincronizar nomes/uso com servidor.
- [ ] Memória por usuário com consentimento, visualização, edição e exclusão.
- [ ] Logs sem conteúdo de tela, valores ou credenciais.

## Fase 6 — Qualidade e lançamento
- [ ] Executar testes unitários, integração e UI.
- [ ] Revisão de segurança e privacidade.
- [ ] Política de privacidade e checklist de publicação.
- [ ] Revisar as regras atuais do Google Play para Accessibility API antes de decidir distribuição.

## Estado desta branch
A branch `feature/chat-history-room` contém histórico local, seleção de provedor, adaptadores Gemini/OpenRouter, monitor local de proteção financeira e a primeira fatia do Phone Use: comandos explícitos para abrir um app não financeiro ou ir à tela inicial, com confirmação. O catálogo exclui pacotes classificados como financeiros. O overlay é um serviço em primeiro plano com notificação e botão para fechar. Ainda não existe planejamento multi-etapas pela IA nem execução de toques, digitação, rolagem ou captura de tela; portanto não é ainda um agente geral de controle do aparelho.

## Entrega de voz desta atualização\nA entrada de voz usa SpeechRecognizer em pt-BR e pede RECORD_AUDIO no momento do uso. A leitura de respostas usa TextToSpeech local. Não há gravação contínua nem envio de áudio bruto pelo app.\n\n## Limites ainda pendentes\nA memória inteligente ainda não está integrada; não salvará preferências automaticamente. Visão de tela e agente de ações continuam desativados: só poderão ser habilitados depois de uma barreira financeira fail-closed compartilhada entre captura, planejamento e execução, com confirmação, botão Stop e verificação do resultado. A classificação atual sinaliza telas, mas não constitui essa barreira.\n\nNenhum teste ou build foi executado após a implementação inicial do Phone Use. A validação do overlay e dos comandos no aparelho permanece pendente.\n\nA URL da API deve ser configurada no app e as chaves dos provedores devem ser definidas no ambiente do backend:
- `GEMINI_API_KEY` e `GEMINI_MODEL`
- `OPENROUTER_API_KEY`, `OPENROUTER_MODEL` e opcionalmente `OPENROUTER_BASE_URL`

Nenhuma compilação ou teste foi executado nesta etapa, conforme solicitado. Todos os itens marcados como aguardando validação continuam pendentes.
