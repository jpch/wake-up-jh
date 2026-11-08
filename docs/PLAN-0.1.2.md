# Plano v0.1.2 — ativação de administrador pelo utilizador

Sintoma: a v0.1.1 bloqueia Guardar com «Ative primeiro Administrador do dispositivo», mas não oferece atalho para o pedido Android. Pedido: botão direto e estado Dono / Administrador / Inativo.

1. Estado testável de acesso (dono tem precedência), botão destacado no topo e oculto quando ativo; refresh por consulta DPM em onResume, incluindo após aceitar/cancelar o pedido.
2. Exceções estritamente manuais ao contrato de não lançar atividades: clique no botão abre ACTION_ADD_DEVICE_ADMIN, com EXTRA_DEVICE_ADMIN para o nosso receiver e EXTRA_ADD_EXPLANATION PT-PT. Resolver apenas uma Activity de sistema e usar componente explícito; falha mostra alternativa manual. Nunca ativar automaticamente nem assumir o resultado do intent. Em Android 13+, mostrar caminho PT-PT para Permitir definições restritas e botão manual ACTION_APPLICATION_DETAILS_SETTINGS para o nosso pacote; nunca alterar/contornar a restrição automaticamente.
3. Modo Administrador mostra indicação de bloqueio Android Nenhum. Explicar que a permissão continua necessária à API de apagar o ecrã, mesmo sem bloquear. O botão não transforma a app em Device Owner.
4. Preservar proibição de lançamentos automáticos no despertar/serviço e APIs de alterar tarefas. Atualizar testes de contrato com exceção estreita de clique manual, testes dos três estados e documentação.
5. Build, testes, lint, revisão/segurança rápida e OSV; PR, CI verde, merge com identidade noreply; v0.1.2 normal/latest com APK e SHA-256. Sem novas permissões, políticas de admin, credenciais ou segredos.

Gate de dispositivo real continua pendente nesta box; O utilizador já confirmou o bloqueio da v0.1.1 no tablet, mas não se pode alegar que a nova UI foi testada fisicamente daqui.
