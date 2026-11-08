# QA, revisão e segurança rápida — v0.1.2

08-11-2026 (Europe/Lisbon). Plano: [PLAN-0.1.2.md](PLAN-0.1.2.md). Trabalho local, sem agentes cloud.

## QA

- Build `assembleDebug`: PASS, versão 0.1.2 / versionCode 3, minSdk 26 e target 37.
- `testDebugUnitTest`: **61 testes, 0 falhas/erros**. Os 52 anteriores mantêm cobertura de movimento/estado/keyguard; +5 testes dos estados de administração e +4 do contrato de atalhos manuais/refresh/restrições.
- `lintDebug`: PASS, 0 erros, 25 avisos não bloqueantes de versões/estilo/tradução; sem baseline de erros.
- `git diff --check`: PASS. Dependências runtime: 38 artefactos, consulta OSV sem advisories devolvidos; sem dependências novas.
- Nenhum tablet ligado à box. O relato de bloqueio de administrador na v0.1.1 é evidência do problema, não de validação física desta correção.

## Aceitação/revisão

**APPROVE, sujeita a CI verde.** Botão destacado no topo; Dono tem precedência sobre Administrador; Inativo permite ativação; aceitar/cancelar/revogar volta a consultar o estado real via DPM em onResume, sem confiar no resultado do intent. Ativo oculta/desativa o botão. Administrador sem dono mostra instrução para bloqueio Nenhum.

Em Android 13+, se inativo, mostra caminho PT-PT para Permitir definições restritas e atalho manual para a ficha da própria app. O Android pode negar e o utilizador decide manualmente. Não há autoativação, promoção a Device Owner, bypass de restrições ou arranque automático da deteção após consentimento.

## Segurança

**PASS, nenhum Critical/High identificado.**

- Fronteira nova: clique explícito local → UI oficial Android de administração ou ficha da app. Único startActivity fica em `DeviceAdminActivation.kt`, com dois callers conhecidos, ambos lambdas de clique em SettingsActivity.
- Ação ADD_DEVICE_ADMIN, EXTRA_DEVICE_ADMIN com o nosso AdminReceiver, EXTRA_ADD_EXPLANATION PT-PT; ficha da app usa ACTION_APPLICATION_DETAILS_SETTINGS e URI package do próprio pacote. Não aceita intents/extras do exterior para escolher alvos.
- Resolve com MATCH_SYSTEM_ONLY, confirma FLAG_SYSTEM/UPDATED_SYSTEM_APP e fixa o componente resolvido; não entrega o pedido/explicação a um handler arbitrário de terceiros. Falhas ActivityNotFound/SecurityException mostram alternativa manual sem retries ocultos.
- Queries de visibilidade limitadas a esses dois intents; nenhuma permissão, política de administrador ou componente exportado novo. Mantém apenas force-lock no receiver.
- Contrato automático mantém-se: serviço/câmara/movimento/MQTT/boot não iniciam atividades nem reordenam tarefas. Testes restringem explicitamente a exceção manual e verificam caller único por botão, extras/handler de sistema, refresh e alvo package próprio.
- Não altera o fluxo keyguard/lockNow, não remove PIN nem concede autorizações. As definições restritas só podem ser permitidas na UI Android pelo utilizador. Dados/credenciais/CI/permissões de release inalterados; sem segredos/dados pessoais adicionados.
- Riscos Medium já acompanhados em [v0.1.1](SECURITY-0.1.1.md) continuam: tablet sem keyguard por opção, política persistente se processo morrer sem cleanup, debug-signed efémero e MQTT TCP opt-in. Não são agravados pelos atalhos manuais.

## Checklist físico a realizar

1. Estado Inativo; cancelar pedido → Inativo; aceitar → Administrador, botão oculto e aviso Nenhum; revogar no Android → regressar → Inativo.
2. Em Device Owner: Dono e sem pedido redundante de administrador.
3. Android 13+ sideload: se negar por Definições restritas, tocar Abrir definições da app, permitir manualmente no menu ⋮ quando existir, regressar e tocar de novo na ativação.
4. Depois do consentimento, permitir câmara, ativar deteção e Guardar; confirmar que já não aparece o toast de administrador em falta.
5. Movimento/despertar continuam sem abrir HA/qualquer app ou ecrã de configuração. Repetir validação sem keyguard e de câmara com ecrã apagado conforme README.
