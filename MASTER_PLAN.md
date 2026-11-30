# PHONE AI PRO — MASTER PLAN

## Princípios
- Android nativo, arquitetura modular e APIs reais.
- Sem botões decorativos, respostas simuladas ou funções falsas.
- Segredos exclusivamente no backend.
- Itens só são marcados como concluídos após implementação e verificação.

## Fase 1 — Fundação
- [x] Repositório público e documentação inicial.
- [x] Estrutura Android Kotlin + Jetpack Compose.
- [x] Backend FastAPI com endpoint de saúde e conversa.
- [x] Adaptador server-side para provedor compatível com OpenAI.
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

## Fase 3 — Memória e personalização
- [ ] Memória por usuário com consentimento.
- [ ] Visualização, edição e exclusão de dados.
- [ ] Preferências de resposta e personalidade configurável.
- [ ] Configurações de endpoint e diagnóstico de conexão.

## Fase 4 — Recursos Android
- [ ] Análise de tela iniciada pelo usuário.
- [ ] AccessibilityService opt-in, com explicação, indicador visível e botão de parada.
- [ ] Confirmação antes de ações sensíveis e escopo limitado.

## Fase 5 — Qualidade e lançamento
- [ ] Testes unitários, integração e UI.
- [ ] Revisão de segurança e privacidade.
- [ ] Observabilidade sem conteúdo sensível.
- [ ] Política de privacidade e checklist de publicação.

## Registro desta branch
A branch `feature/chat-history-room` contém a primeira implementação de histórico local, gerenciamento de conversas e contexto enviado ao modelo. A compilação e os testes ainda não foram executados por decisão do usuário; portanto, esses recursos permanecem aguardando validação.

Nenhum item será considerado concluído sem implementação e verificação correspondentes.
