# Proteção de aplicativos financeiros

## Regra obrigatória

O PHONE AI PRO não deve operar aplicativos bancários, carteiras digitais, pagamentos, investimentos ou criptoativos. A regra é um bloqueio, não apenas uma confirmação: não tocar, digitar, rolar, abrir fluxos de pagamento, capturar a tela para a IA nem enviar conteúdo financeiro ao backend.

## Defesa em camadas

1. Android local primeiro: FinancialAppGuard.inspect(packageName, visibleTexts) deve ser consultado antes de qualquer leitura/captura da tela, antes de pedir um plano à IA e imediatamente antes de cada ação de acessibilidade.
2. Bloqueio por pacote: identificar categorias financeiras pelo ID do aplicativo e por uma lista de pacotes conhecidos.
3. Bloqueio por conteúdo visível: reconhecer indicadores de alto sinal, como Pix, transferência, saldo, extrato, fatura, boleto, cartão, pagamento e investimento.
4. Falha segura: se a tela for classificada como financeira, encerrar a tarefa, não enviar imagem/texto ao provedor e mostrar um aviso local. O modelo não pode liberar o bloqueio.
5. Sem dados sensíveis em logs: não registrar texto da tela, valores, dados bancários, números de cartão ou credenciais.

## Limitações e próxima integração

A classe FinancialAppGuard é a política local inicial. Ela ainda precisa ser conectada ao AccessibilityService, ao leitor/capturador de tela e ao executor de ferramentas em todos os pontos de entrada. A detecção por nome de pacote e palavras visíveis não é infalível; por isso, a versão de produção também deve ter uma lista explícita de aplicativos bloqueados configurável localmente e uma política conservadora para telas ambíguas.

O bloqueio não deve ser contornado por configuração, prompt, resposta do modelo ou chamada do backend. O usuário deve continuar podendo abrir e usar esses aplicativos manualmente, fora do controle da IA.
