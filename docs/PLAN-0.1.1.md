# Plano v0.1.1 — apagar o ecrã sem bloquear

Pedido: distinguir apagar o painel de bloquear o dispositivo; acordar na app que já estava aberta, sem keyguard.

1. Introduzir política de keyguard com adaptador Android e núcleo testável: Device Owner chama `setKeyguardDisabled(admin, true)` ao ativar/arrancar e confirma o resultado; preferências guardam se a alteração foi aplicada pela app para reposição ao desativar/parar.
2. Manter `lockNow()` apenas como mecanismo de suspensão do ecrã, com verificação de ausência de PIN/padrão/password imediatamente antes. Se a desativação for recusada, não bloquear nem tentar contornar credenciais.
3. Nunca lançar/reabrir/trazer à frente HA ou qualquer app; nenhum `startActivity` ou reordenação de tarefas no código. Acrescentar opção «Desativar ecrã de bloqueio», ligada por omissão quando a app é dona do dispositivo. Modo administrador sem dono usa `requestDismissKeyguard` apenas numa Activity própria já visível, sem abrir atividades nem mudar a tarefa em primeiro plano; com outra app visível, exige bloqueio Android «Nenhum». Não é equivalente a Device Owner.
4. Repor a política aplicada pela app ao parar/desativar (incluindo UI, serviço e arranque com a função desligada); manter registo persistente se a reposição falhar para permitir nova tentativa.
5. Testes JVM da política: sucesso, recusa, PIN, reposição, revogação de dono, fallback e proibição de `lockNow` nos casos inseguros. Reexecutar build/testes/lint, OSV e revisão obrigatória de segurança.
6. PR e merge só após CI verde; v0.1.1 em release normal, marcada latest, com APK debug-signed e checksum (sem criar segredos).

Riscos: desativar keyguard reduz proteção física de um tablet dedicado (pedido explícito). Nunca eliminar PIN/password, alterar barra de estado ou chamar APIs privadas. A política de Device Owner persiste se o Android matar o processo sem callbacks; na próxima execução/desativação a app reconcilia o registo. Sem teste físico, não garantir comportamento OEM. Assinatura debug efémera mantém a limitação de atualizações já documentada.
