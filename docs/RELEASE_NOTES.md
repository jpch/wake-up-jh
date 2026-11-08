## v0.1.2 — ativação de administrador diretamente nas definições

- Botão destacado «Ativar administrador do dispositivo» abre o pedido oficial Android, com explicação PT-PT e confirmação/cancelamento pelo utilizador.
- Estado Dono / Administrador / Inativo atualizado ao regressar à app; botão oculto quando já ativo. Modo Administrador mostra aviso para escolher bloqueio Android «Nenhum».
- Android 13+: indicação «Se o Android negar: Definições > Apps > Wake-up JH > ⋮ > Permitir definições restritas» e botão «Abrir definições da app». A autorização permanece manual; não contorna restrições do sistema.
- Explicação de que administrador continua necessário à API de apagar o ecrã, mesmo sem o bloquear. Estes atalhos não transformam a app em Device Owner.
- Única exceção à regra de não abrir atividades: cliques explícitos nestes dois botões abrem exclusivamente ecrãs oficiais de sistema. Movimento, MQTT e despertar não abrem/reabrem/trazem nenhuma app para a frente. Comportamento sem keyguard da v0.1.1 mantido.

Release normal/latest, APK debug-signed e checksum SHA-256. Chave debug efémera: atualizar de versões anteriores pode exigir reinstalação/reposição em modo dono. Sem novos segredos de assinatura. Teste físico da nova ativação/restrições permanece pendente nesta box; ver README.
