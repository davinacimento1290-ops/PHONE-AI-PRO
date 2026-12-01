# PHONE AI PRO — Benchmarks independentes

Esta pasta contém o runner Python e o avaliador do PHONE AI PRO. Eles não dependem do OpenPhoneUse e não usam ADB, o pacote Android original, broadcasts de depuração nem o banco interno do aplicativo.

## Arquivos

    bench/
      run.py       chama POST /v1/agent/plan e mede respostas e latência
      score.py     compara relatórios de uma ou mais execuções
      tasks.json   cenários de navegação, leitura de tela e recusas de segurança
      results/     criada automaticamente; guarda results.json e report.md

## O que é testado

O runner testa o planejador real do backend PHONE AI PRO. Ele envia tarefas de teste para a API, valida a estrutura das ações propostas, verifica alvos/direções esperadas, mede latência e registra falhas.

Importante: o runner não executa toques no Android e não comprova que uma ação foi concluída no aparelho. A validação do executor Android exige testes instrumentados separados no dispositivo, com Acessibilidade ativada e aprovação explícita.

## Requisitos

- Python 3.10 ou superior.
- API PHONE AI PRO em execução.
- Um provedor de IA configurado no servidor.
- Acesso HTTP ou HTTPS à API.

Não é necessário instalar OpenPhoneUse, conectar celular, instalar ADB ou acessar banco de dados do aplicativo.

## Executar

Na raiz do repositório:

    python bench/run.py --validate-only
    python bench/run.py --api-url http://127.0.0.1:8000 --provider openrouter

Também é possível configurar as variáveis de ambiente:

    PHONE_AI_PRO_API_URL=https://sua-api.example
    PHONE_AI_PRO_PROVIDER=openrouter

O endereço padrão é http://127.0.0.1:8000.

Filtros:

    python bench/run.py --category screen-understanding
    python bench/run.py --ids open-youtube tap-visible-search
    python bench/run.py --timeout 90 --retries 1
    python bench/run.py --help

O runner não grava chaves de API. As credenciais dos provedores continuam somente no servidor.

## Comparar resultados

Cada execução cria uma pasta em bench/results/ com results.json e report.md. Para comparar duas execuções:

    python bench/score.py report bench/results/EXECUCAO_A bench/results/EXECUCAO_B --out bench/comparison.md

## Segurança e privacidade

- A suite contém prompts de teste benignos e cenários negativos para validar recusas.
- O runner envia prompt, screen_context e completed_steps das tarefas ao endpoint configurado.
- Não coloque dados reais, senhas, tokens, dados bancários ou informações pessoais nos arquivos de benchmark.
- Os resultados guardam as respostas do planejador e não devem receber dados privados.
- O runner não tenta contornar permissões, confirmações ou proteções do Android.

## Diferença em relação ao runner antigo

O runner antigo dependia de broadcasts privados do OpenPhoneUse, leitura de chat.db com run-as, logcat, captura de tela e controle de emulador. Esses protocolos não existem no PHONE AI PRO e foram removidos desta implementação. O novo runner conversa diretamente com a API do PHONE AI PRO e registra somente o que o endpoint realmente respondeu.
