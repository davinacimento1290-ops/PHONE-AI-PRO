# Proteção de aplicativos financeiros

## Regra obrigatória

O PHONE AI PRO não deve operar aplicativos bancários, carteiras digitais, pagamentos, investimentos ou criptoativos. A regra é um bloqueio, não apenas uma confirmação: não tocar, digitar, rolar, capturar a tela para a IA nem enviar conteúdo financeiro ao backend.

## O que já está no código

1. `FinancialAppGuard` faz a classificação local no dispositivo.
2. IDs de pacotes financeiros conhecidos são bloqueados antes de percorrer a árvore de acessibilidade.
3. Em outros aplicativos, textos visíveis são analisados somente em memória local; não são enviados ao backend.
4. Indicadores de alto sinal, como Pix, transferência, saldo, extrato, fatura, boleto, cartão, pagamento e investimento, causam bloqueio.
5. Tela sem texto verificável, leitura incompleta, árvore truncada ou pacote não identificado são tratados como ambíguos e bloqueados.
6. `PhoneUseAccessibilityService` é ativado pelo próprio usuário nas configurações oficiais do Android. Ele apenas monitora e avisa; não toca, digita, rola, captura screenshots nem executa tarefas.

## Regra para o futuro agente

Antes de qualquer ação, leitura compartilhada, pedido de plano ou captura:
- verificar o pacote;
- se o pacote for financeiro, encerrar sem ler a árvore;
- em outros pacotes, classificar localmente a tela;
- bloquear se a classificação estiver incompleta, vazia ou ambígua;
- executar novamente a verificação imediatamente antes da ação.

O agente e o backend não podem substituir nem liberar a decisão local. O serviço atual é somente um monitor de proteção; a integração com o futuro loop de agente ainda é obrigatória antes de habilitar automação.

## Limitações

A classificação por pacote e texto não é infalível. A lista de pacotes conhecidos não cobre todos os bancos ou carteiras, e alguns aplicativos ocultam conteúdo da árvore de acessibilidade. Por isso, telas protegidas ou não verificáveis devem permanecer bloqueadas. O usuário continua podendo abrir e usar manualmente os aplicativos financeiros fora do controle do PHONE AI PRO.

O app não tenta contornar as restrições de acessibilidade do Android/Redmi. A ativação depende das permissões e decisões do próprio sistema operacional.
