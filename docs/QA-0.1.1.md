# QA e revisão de código — v0.1.1

08-11-2026 (Europe/Lisbon). Plano: [PLAN-0.1.1.md](PLAN-0.1.1.md). Trabalho local, sem agentes cloud.

## Resultados locais

- `assembleDebug`: PASS; metadados APK confirmados por aapt: `app.wakeupjh`, 0.1.1 / versionCode 2, minSdk 26, targetSdk 37.
- `testDebugUnitTest`: **52 testes, 0 falhas/erros**. Mantém os 29 anteriores; acrescenta 19 de política keyguard e 4 de contrato de tarefa/atividades.
- `lintDebug`: PASS, 0 erros, 26 avisos não bloqueantes (estilo KTX, strings/tradução e versões). Sem baseline ou supressão de erros.
- Inventário runtime + API OSV: 38 artefactos Maven, 0 advisories devolvidos.
- `git diff --check`: PASS.
- `adb devices`: nenhum tablet ligado; nenhuma alteração de política foi executada num dispositivo real.

## Novos testes

- Device Owner aplica a política e confirma o resultado antes de `lockNow()`.
- Marcador persistente escrito antes da alteração Android; repor só a política aplicada pela app; repor é idempotente e recuperável após reinício do processo.
- Falha na desativação, PIN existente/adicionado durante o fluxo e administrador revogado nunca chegam ao mecanismo de apagar.
- Nova verificação de credenciais imediatamente antes de apagar; falha de reposição mantém o marcador e impede continuar como se tivesse sucesso.
- Sem dono não chama API exclusiva de dono; opção desligada repõe política e passa a fallback de UI já visível, sem abrir tarefas.
- Contrato estrutural: nenhum startActivity/startActivities/startIntentSender, launch intent, FLAG_ACTIVITY_NEW_TASK ou API de reordenação no código principal; só existe a Activity de definições no manifest; sem setStatusBarDisabled/reset de credenciais. `requestDismissKeyguard` usa apenas Activity própria já existente, referenciada fracamente e removida ao sair da UI.

## Revisão e segurança

Revisão de código: **APPROVE**, condicionada a CI verde. O único `lockNow()` fica no adaptador, acessível através da política que verifica credenciais e sucesso de Device Owner. Parar/desativar/opção OFF repõe o keyguard e persiste falhas para nova tentativa. MQTT OFF continua a significar apagar e não desativar a função. Não abre nenhuma app no despertar nem troca de tarefa. Segurança: ver [SECURITY-0.1.1.md](SECURITY-0.1.1.md).

## Validação física pendente

O checklist do README foi ampliado: dono + Deslizar sem PIN → ativar → apagar/acordar sem keyguard; outra app diferente do HA permanece na mesma tarefa; parar/desligar opção repõe keyguard; PIN manual impede a função sem o apagar; modo administrador exige Android Nenhum. Também continuam pendentes câmara com ecrã apagado, boot OEM, HA real e 24h de estabilidade.

No modo administrador apenas, `requestDismissKeyguard` não pode ser invocado por uma app arbitrária para remover o keyguard sobre outra app sem uma Activity visível. Para respeitar o pedido de não trazer nada à frente, a implementação não abre um helper; exige bloqueio Nenhum ou Device Owner. Os testes JVM não provam comportamento físico/OEM.
