# Segurança e privacidade

- Não incluir API keys, tokens ou senhas no APK, Git ou logs.
- Usar HTTPS em produção.
- Aplicar autenticação, rate limiting e quotas antes de abrir a API ao público.
- Não registrar prompts, respostas ou dados pessoais por padrão.
- Implementar controles de retenção e exclusão de histórico.
- Qualquer AccessibilityService deve ser ativado manualmente, com finalidade explícita, indicador visível, escopo limitado e mecanismo de parada.
- Não coletar conteúdo de outros apps em segundo plano nem contornar permissões do Android.
- Validar tamanho e frequência das entradas no servidor.