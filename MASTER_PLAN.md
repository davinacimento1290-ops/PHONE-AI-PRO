# PHONE AI PRO — MASTER PLAN

## Referência de paridade com OpenPhoneUse

A lista completa de capacidades, módulos pendentes e critérios de validação está em [`docs/OPENPHONEUSE_PARITY.md`](docs/OPENPHONEUSE_PARITY.md). O objetivo é portar o motor de uso do telefone, não copiar a interface nem depender do aplicativo original.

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

## Benchmark Python independente do PHONE AI PRO
- [x] Criar bench/run.py para chamar diretamente POST /v1/agent/plan.
- [x] Remover dependências do runner antigo: ADB, pacote com.phoneuse, broadcasts DEBUG, chat.db e serviço OpenPhoneUse.
- [x] Criar bench/tasks.json com casos de navegação, leitura de tela e recusas de segurança.
- [x] Criar bench/score.py para comparar execuções e latência.
- [x] Documentar instalação, execução, variáveis e limites em bench/README.md.
- [x] Adicionar testes automatizados do runner e do avaliador no backend/tests.
- [x] Integrar validação da suite e compilação Python ao Backend CI.
- [ ] Confirmar o Backend CI mais recente e executar a suite contra a API real com provedor configurado.
- [ ] Criar testes instrumentados separados para validar o executor Android no aparelho; o runner Python não simula nem declara ações físicas concluídas.

## Integração do motor OpenPhoneUse (sem interface)
- [x] Importar e adaptar somente o núcleo de árvore de acessibilidade, modelo de nós, leitura multi-janela, detecção de oclusão e compressão de tela.
- [x] Preservar a interface, chat, menus, identidade visual e serviço flutuante próprios do PHONE AI PRO.
- [x] Não importar Activities, Composables, telas, navegação visual ou tema do OpenPhoneUse.
- [x] Redigir valores de campos editáveis/senha antes de formar o contexto enviado ao modelo.
- [x] Registrar atribuição e licença MIT em THIRD_PARTY_NOTICES.md.
- [x] Integrar resolução de elementos numerados ao toque usando árvore nova e revalidação do nó vivo por caminho/posição.
- [x] Implementar captura local de screenshot via AccessibilityService.takeScreenshot (Android 11+), recusando telas financeiras/incompletas e falhas de captura segura.
- [x] Marcar screenshot com índices de elementos usando geometria Set-of-Mark adaptada do OpenPhoneUse.
- [ ] Integrar imagem ao contrato multimodal do backend, com consentimento explícito e redação de dados antes do envio ao provedor.
- [x] Portar geometria de swipe, pinça, rotação e swipe de dois dedos, com limites de duração e proteção das bordas do sistema; testes escritos, ainda não executados.


## Núcleo do agente independente (antes da integração)
- [x] Criar AgentLoopCore Kotlin independente da interface e de dependências do OpenPhoneUse.
- [x] Definir portas injetáveis para planejador, leitura de tela, executor, aprovação, cancelamento e estabilização da interface.
- [x] Limitar cada execução a no máximo 15 ações e exigir aprovação para cada ação.
- [x] Revalidar a tela após cada ação e interromper quando ela não puder ser verificada.
- [x] Detectar repetição contínua da mesma tela para evitar loops.
- [x] Omitir conteúdo digitado dos registros de etapas.
- [x] Criar testes unitários isolados para o núcleo e registry (ainda não executados no CI).
- [x] Implementar política central AgentActionPolicy, pura e testável, antes da aprovação e execução; proteções Android continuam como autoridade final.
- [ ] Implementar journal e histórico persistente de tarefas em Room (planejado; ainda não gravar metas, texto digitado, conteúdo de tela ou credenciais).
- [x] Criar registry modular com roteamento único por ação e rejeição de módulos/ações duplicados.
- [x] Criar módulos especializados AppLaunchAgentModule, NavigationAgentModule, TapAgentModule, SearchInputAgentModule, ScrollAgentModule e GestureAgentModule, delegando ao executor Android existente.
- [x] Criar adaptadores Android para planejador, leitura segura de tela, aprovação injetável, cancelamento e estabilização.
- [x] Integrar AgentLoopCore ao fluxo de chat por PhoneAgentRuntime, reutilizando o diálogo Compose para aprovar cada ação sem duplicar o executor Android.
- [ ] Executar testes unitários Kotlin e testes backend (testes de política, gestos e geometria foram adicionados; execução ainda pendente).
- [ ] Fazer uma única compilação Android completa após terminar a integração.
- [ ] Validar ações no aparelho real.

## Observação sobre o benchmark OpenPhoneUse
O repositório de referência usa a pasta `bench/`, com `bench/run.py` e `bench/score.py`; não há uma pasta `banco/` na árvore pública atual. O runner original do OpenPhoneUse é um harness de benchmark de dispositivo e depende de ADB, do package `com.phoneuse`, broadcasts de debug e leitura de `chat.db`. O runner atual do PHONE AI PRO foi separado disso e chama a API de planejamento; ele mede o planejador, não a execução física no Android.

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
- [x] Executar swipe, pinça/zoom, rotação e swipe de dois dedos após aprovação e inspeção local da tela; o planejador/backend ainda precisa oferecer esses esquemas para uso pela IA.
- [x] Voltar e ir à tela inicial após inspeção local completa.
- [x] Prévia e aprovação explícita antes de cada ação.
- [x] Serviço flutuante em primeiro plano com estado da etapa e botão Parar.
- [x] Limite de 15 ações por tarefa e verificação da tela entre ações.
- [ ] Retomada de tarefas após morte do processo ou reinicialização.
- [x] Recuperação segura de falha: reler tela e replanejar sem repetir a ação física automaticamente.
- [ ] Progresso persistente em Room.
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
A branch de trabalho é feature/chat-history-room. O agente foi ampliado para um ciclo de uma ação por vez: o modelo recebe o objetivo e, após cada aprovação e execução, recebe uma nova árvore textual da tela para escolher o próximo passo. As ações permitidas no cliente Android incluem abrir app não financeiro, ler rótulos visíveis, tocar em um controle único, preencher campos de busca/endereço, rolar uma lista identificada, usar Voltar/Início e executar swipe, pinça, rotação ou swipe de dois dedos com aprovação. A API de planejamento ainda precisa ser alinhada para propor os novos esquemas de gesto. O limite é de 15 ações por tarefa.

O serviço já consegue capturar localmente screenshots marcados com índices, usando a API oficial de captura do AccessibilityService no Android 11+. Telas financeiras, incompletas ou com captura recusada são bloqueadas; nenhuma tentativa alternativa contorna telas seguras. A imagem ainda não é enviada nem interpretada pelo modelo: falta adaptar o endpoint multimodal do backend e obter consentimento explícito para compartilhar a tela com o provedor escolhido. Elementos numerados agora podem ser tocados por índice após reconstrução da árvore e revalidação do nó vivo. O serviço registra revisões de eventos para espera adaptativa; falhas de ação provocam releitura e replanejamento, sem repetir cegamente a ação. Valores de campos de senha são omitidos. O texto visível da tela pode ser enviado ao provedor Gemini/OpenRouter selecionado para planejar a próxima ação, e a interface informa isso antes da aprovação. Pacotes e telas financeiras, alvos ambíguos e controles associados a operações sensíveis são bloqueados localmente. Envio de mensagens, publicação, compra, pagamento, exclusão, alterações de segurança, submissão de formulários, digitação de senhas e códigos não fazem parte das ações permitidas.

A referência arquitetural e de código é o projeto público OpenPhoneUse (MIT). Foram adaptados componentes selecionados: leitor de árvore/janelas, modelo de nós, oclusão, compressão, geometria de gestos de dois dedos, proteção de bordas e marcação visual de screenshot. Não foi copiado o runtime inteiro nem seus módulos de UI, autenticação ou cliente de modelo. A interface, chat, menus, tema, navegação e serviço flutuante continuam sendo do PHONE AI PRO. A atribuição e o texto da licença estão em THIRD_PARTY_NOTICES.md. A integração do leitor estruturado já alimenta o contexto da IA; a resolução de nós do motor ainda precisa ser ligada a todas as ações.

A política central, os módulos Android especializados e os adaptadores das portas foram gravados na branch de trabalho. O botão “Executar no celular” agora usa PhoneAgentRuntime e AgentLoopCore; o diálogo Compose entrega a aprovação individual e o resultado é salvo na conversa. O journal Room de tarefas ainda está pendente. Os testes foram escritos, porém ainda não foram executados; nada nesta etapa está confirmado por compilação ou teste em aparelho real. Os gestos de swipe, pinça, rotação e dois dedos agora estão implementados no lado Android, com limites e inspeção da tela, mas ainda precisam de testes executados e validação em aparelho. A captura local e a marcação visual também foram adicionadas; a interpretação multimodal no backend continua pendente. Tarefas em segundo plano sem a interface e retomada após reinicialização continuam fora do escopo desta revisão.
