# PHONE AI PRO — MASTER PLAN

## Princípios
- Android nativo, arquitetura modular e APIs reais.
- Sem botões decorativos, respostas simuladas ou funções falsas.
- Segredos exclusivamente no backend.
- Itens só são marcados como concluídos após implementação e verificação.
- A proteção financeira é local, fail-closed e não pode ser liberada pelo modelo ou backend.
- Ações no telefone são executadas pelo serviço Android de Acessibilidade, nunca por instruções textuais fingindo que a ação ocorreu.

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
- [x] Endpoint de planejamento estruturado POST /v1/agent/plan.
- [x] Planejamento de uma única próxima ação por chamada.
- [x] Ciclo de replanejamento com objetivo, histórico de etapas e contexto da tela atual.
- [x] Catálogo local de aplicativos lançáveis, sem permissão ampla QUERY_ALL_PACKAGES.
- [x] Abrir aplicativos não financeiros.
- [x] Ler árvore de acessibilidade com rótulos e estados de controles visíveis.
- [x] Tocar em controle identificado por rótulo único, com validação da tela atual.
- [x] Preencher somente campos editáveis identificados como busca/endereço; sem submeter ou pressionar Enter.
- [x] Rolar uma lista somente quando o alvo rolável é identificado sem ambiguidade.
- [x] Voltar e ir à tela inicial após inspeção local completa.
- [x] Prévia e aprovação explícita antes de cada ação.
- [x] Serviço flutuante em primeiro plano com estado da etapa e botão Parar.
- [x] Limite de 15 ações por tarefa e verificação da tela entre ações.
- [ ] Retomada de tarefas após morte do processo ou reinicialização.
- [ ] Progresso persistente e recuperação de falhas transitórias.
- [ ] Testes instrumentados em aparelho real com diferentes fabricantes e versões Android.

## Fase 4 — Segurança e privacidade
- [x] Política Kotlin local para detectar pacotes e textos financeiros.
- [x] Bloqueio fail-closed quando a tela não pode ser verificada.
- [x] Valores de campos marcados como senha omitidos da árvore enviada ao modelo.
- [x] Texto de tela enviado somente para o provedor escolhido quando a tarefa aprovada precisa de uma próxima etapa.
- [x] Bloqueio local de rótulos associados a envio, compra, pagamento, exclusão, confirmação e segurança.
- [x] Digitação limitada a campos de busca/endereço, sem submissão.
- [x] Alvos ambíguos ou listas roláveis não identificadas são recusados.
- [ ] Redação adicional de dados pessoais, códigos e números sensíveis que apareçam fora de campos de senha.
- [ ] Testes automatizados específicos da política financeira e dos bloqueios de ações.
- [ ] Revisão de segurança específica para Xiaomi HyperOS.
- [ ] Auditoria de privacidade, política de retenção e logs sem conteúdo de tela ou credenciais.

## Fase 5 — Assistência de programação
- [x] Instruções de sistema para gerar código executável, revisar arquitetura, diagnosticar bugs e propor testes.
- [x] Orientação para não alegar compilação, execução ou testes que não ocorreram.
- [ ] Fluxo de anexar arquivos de projeto ao chat para análise contextual.
- [ ] Integração com ferramentas reais de execução/testes em ambiente isolado.
- [ ] Histórico de alterações e diff antes de aplicar mudanças em arquivos.

## Fase 6 — Qualidade e lançamento
- [ ] Executar testes backend no CI após esta revisão.
- [ ] Compilar APK Android no CI após esta revisão.
- [ ] Testar instalação, permissões, overlay e execução em aparelho real.
- [ ] Testar leitura, toque, digitação de busca, rolagem e cancelamento em apps comuns.
- [ ] Revisar regras atuais da Google Play para Accessibility API e serviços em primeiro plano.
- [ ] Política de privacidade e checklist de publicação.

## Estado atual
A branch de trabalho é feature/chat-history-room. O agente foi ampliado para um ciclo de uma ação por vez: o modelo recebe o objetivo e, após cada aprovação e execução, recebe uma nova árvore textual da tela para escolher o próximo passo. As ações atualmente permitidas são abrir app não financeiro, ler rótulos visíveis, tocar em um controle único, preencher campos de busca/endereço, rolar uma lista identificada e usar Voltar/Início. O limite é de 15 ações por tarefa.

O serviço não envia screenshots. Valores de campos de senha são omitidos. O texto visível da tela pode ser enviado ao provedor Gemini/OpenRouter selecionado para planejar a próxima ação, e a interface informa isso antes da aprovação. Pacotes e telas financeiras, alvos ambíguos e controles associados a operações sensíveis são bloqueados localmente. Envio de mensagens, publicação, compra, pagamento, exclusão, alterações de segurança, submissão de formulários, digitação de senhas e códigos não fazem parte das ações permitidas.

A referência arquitetural analisada foi o projeto público OpenPhoneUse (MIT), especialmente seu modelo de módulos de ferramentas, leitura de árvore de acessibilidade, validação do alvo na tela atual e loop de replanejamento. O PHONE AI PRO mantém sua própria implementação Kotlin/FastAPI; não foi copiado nem substituído pelo projeto de referência.

A implementação foi gravada na branch de trabalho, mas ainda não está confirmada por compilação, testes de CI ou teste em aparelho real. Swipe, gestos de pinça, screenshot/visão de pixels, tarefas em segundo plano sem a interface e retomada após reinicialização continuam fora do escopo desta revisão.
