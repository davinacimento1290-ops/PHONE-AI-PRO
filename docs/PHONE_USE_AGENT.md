# PHONE AI PRO — Phone Use Agent

## Fluxo implementado
1. O usuário escreve um pedido e escolhe **Executar no celular**.
2. O backend pede ao provedor selecionado um plano JSON.
3. O planejador aceita somente cinco etapas ou menos e apenas as ferramentas `open_app`, `go_home` e `go_back`.
4. O Android valida novamente a resposta, mostra as etapas e exige confirmação.
5. O executor resolve o nome do app no catálogo local, verifica novamente a política financeira e executa a ação.
6. O overlay em primeiro plano mostra a etapa atual. **Parar** define o estado de cancelamento, verificado antes da próxima etapa.

## Ferramentas permitidas
- `open_app`: abre um app lançável encontrado localmente, desde que o pacote não seja classificado como financeiro.
- `go_home`: navegação global Home por Acessibilidade, após inspeção local completa da tela atual.
- `go_back`: navegação global Back por Acessibilidade, após inspeção local completa da tela atual.

## Segurança
- O modelo não escolhe nomes de pacotes nem executa comandos Android diretamente.
- O backend nunca recebe a lista de apps instalados ou o conteúdo da tela.
- A política financeira é verificada localmente; telas financeiras, desconhecidas ou cuja inspeção esteja incompleta bloqueiam Back/Home.
- Não existe permissão para o modelo alterar essa política.
- Cada plano requer confirmação do usuário.
- O botão Parar é consultado entre as etapas; uma ação Android já iniciada não pode ser revertida automaticamente.

## Ainda não disponível
Não há toque arbitrário em coordenadas ou nós, digitação, rolagem, leitura remota da tela, screenshots, envio de mensagens, exclusão, publicação, compras, pagamentos ou operações financeiras. Não há execução autônoma invisível. O serviço flutuante é visível e acompanhado de notificação persistente.

## Requisitos no dispositivo
- Acesso à API configurada no app.
- Permissão **Exibir sobre outros apps** para o overlay.
- Acessibilidade ativada para Back/Home.
- No Xiaomi HyperOS, o usuário pode precisar liberar manualmente as configurações restritas do app.

## Validação
A implementação foi enviada à branch `feature/chat-history-room`. A compilação Android, os testes de backend e a validação no aparelho devem ser confirmados pelos workflows e por teste real; não presumir sucesso apenas pelo commit.
