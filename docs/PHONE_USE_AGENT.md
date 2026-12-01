# PHONE AI PRO — Phone Use

## Implementado nesta etapa

- O chat reconhece comandos explícitos para abrir um aplicativo instalado ou ir à tela inicial.
- Antes de executar, o app mostra uma confirmação.
- O catálogo usa a visibilidade de apps lançáveis do Android e não solicita `QUERY_ALL_PACKAGES`.
- Aplicativos cujo pacote é classificado como financeiro são excluídos do catálogo e verificados novamente antes da abertura.
- Um serviço em primeiro plano mantém uma notificação e mostra um overlay com o estado da tarefa. O usuário pode fechar o overlay.
- A permissão de sobreposição é solicitada somente quando o usuário tenta executar uma tarefa.

## Exemplos suportados

- `Abra o YouTube`
- `Abrir Configurações` (se o pacote estiver visível e não for classificado como financeiro)
- `Ir para tela inicial`

O nome depende do rótulo do aplicativo instalado no idioma do aparelho.

## Ainda não implementado

- Planejamento de tarefas em várias etapas pelo modelo de IA.
- Toques, digitação, rolagem e leitura de conteúdo por acessibilidade.
- Retomada confiável após encerramento pelo sistema, reinicialização ou restrições de bateria.
- Progresso por etapa e cancelamento de uma sequência de ações.
- Testes automatizados e validação em aparelhos Xiaomi/HyperOS.

## Limites de segurança

A IA ainda não recebe permissão para gerar ações arbitrárias. A próxima etapa deve usar uma lista fechada de ferramentas, validar cada alvo localmente, verificar o estado financeiro antes de qualquer inspeção/ação e pedir confirmação antes de ações sensíveis. Não adicionar permissões amplas ou bibliotecas enormes sem uma necessidade técnica concreta.
