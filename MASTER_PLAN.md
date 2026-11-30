# PHONE AI PRO — MASTER PLAN

## Princípios
- Android nativo, arquitetura modular e APIs reais.
- Sem botões decorativos, respostas simuladas ou funções falsas.
- Segredos exclusivamente no backend.
- Itens só são marcados como concluídos após implementação e verificação.
- O bloqueio financeiro é local, obrigatório e não pode ser liberado pelo modelo ou backend.

## Fase 1 — Fundação
- [x] Repositório público e documentação inicial.
- [x] Estrutura Android Kotlin + Jetpack Compose.
- [x] Backend FastAPI com endpoint de saúde e conversa.
- [x] Adaptador server-side inicial para provedor compatível com OpenAI.
- [ ] Adaptadores Gemini e OpenRouter com seleção nas configurações.
- [ ] Executar testes automatizados do backend no CI.
- [ ] Compilar APK e validar instalação em dispositivo.
- [ ] Publicar backend e configurar variáveis no Railway.

## Fase 2 — Chat avançado (implementação em andamento)
- [x] Persistência local de conversas e mensagens com Room (código adicionado; aguardando validação).
- [x] Criar e alternar conversas.
- [x] Renomear e excluir conversas.
- [x] Enviar contexto recente da conversa para a IA (API e cliente atualizados; aguardando validação).
- [ ] Estados completos de erro, repetição e cancelamento.
- [ ] Streaming de respostas.
- [ ] Paginação e pesquisa do histórico.

## Fase 3 — Agente Phone Use
- [ ] Loop de agente com ferramentas estruturadas e limite de passos.
- [ ] Leitura de árvore de acessibilidade e captura de tela com consentimento.
- [ ] Verificação da tela atual imediatamente antes de cada ação.
- [ ] Painel flutuante com progresso real e botão Stop.
- [ ] Confirmação explícita de ações sensíveis.
- [ ] Bloqueio financeiro local integrado antes de captura, envio ao modelo e execução.
- [ ] Bloquear telas protegidas ou de classificação ambígua; nunca tentar contornar controles do Android.

## Fase 4 — Segurança e privacidade
- [x] Política Kotlin inicial para detectar pacotes e telas financeiras (ainda não integrada ao serviço de acessibilidade).
- [x] Documento da política de bloqueio financeiro.
- [ ] Integrar a política em todos os pontos de leitura, captura, planejamento e execução.
- [ ] Testes unitários para pacotes e termos financeiros em português.
- [ ] Lista local de apps bloqueados, sem sincronizar nomes/uso com servidor.
- [ ] Não capturar nem enviar telas financeiras aos provedores.
- [ ] Memória por usuário com consentimento, visualização, edição e exclusão.
- [ ] Logs sem conteúdo de tela, valores ou credenciais.

## Fase 5 — Qualidade e lançamento
- [ ] Testes unitários, integração e UI.
- [ ] Revisão de segurança e privacidade.
- [ ] Política de privacidade e checklist de publicação.
- [ ] Revisar as regras atuais do Google Play para Accessibility API antes de decidir distribuição.

## Registro desta branch
A branch `feature/chat-history-room` contém a implementação inicial do histórico local e contexto de conversa. Também recebeu a classe `FinancialAppGuard` e a documentação de proteção financeira. A classe ainda não está ligada ao AccessibilityService, leitor de tela ou executor de ações; portanto, o bloqueio financeiro ainda não está ativo no aplicativo.

A compilação e os testes continuam suspensos por decisão do usuário. Nenhum item aguardando validação será tratado como concluído.
