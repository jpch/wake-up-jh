## v0.1.1 — apagar o ecrã não é bloquear

- Em modo Device Owner, opção «Desativar ecrã de bloqueio» ligada por omissão: aplica `setKeyguardDisabled(admin, true)` ao ativar/arrancar e confirma o resultado antes de suspender com `lockNow()`.
- Ao acordar, mantém exatamente a aplicação/tarefa que já estava em primeiro plano. Não lança, reabre ou traz à frente Home Assistant/outra app, não há Activity auxiliar de wake e não altera a barra de estado.
- Ao parar/desativar a função ou desligar a opção, repõe o keyguard que a app tinha desativado. PIN/padrão/password existentes nunca são removidos; se existirem ou a política falhar, a app recusa a função em vez de bloquear.
- Fallback `requestDismissKeyguard` apenas numa Activity própria já visível. Sem Device Owner e com outra app à frente, configurar manualmente bloqueio Android «Nenhum»; a app nunca troca de tarefa para desbloquear.
- Novos testes JVM de política, reposição/falhas/PIN e contrato de ausência de lançamentos de atividades.

Release normal, não pré-release, marcada latest. APK debug-signed com chave efémera do runner: atualizar de v0.1.0 pode exigir reinstalação/reposição em modo dono por incompatibilidade de assinatura. Não foram criados segredos de assinatura.

Compatibilidade física ainda não validada. Ver README para comando Device Owner, checklist e restrições de boot Android 15+. Se o processo for terminado sem callbacks, a política pode persistir até abrir a app e usar «Parar já».
