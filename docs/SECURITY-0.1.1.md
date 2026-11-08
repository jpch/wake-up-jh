# Revisão de segurança — delta v0.1.1

08-11-2026 (Europe/Lisbon). Revisão obrigatória antes de merge/release. Mantém a análise base [v0.1.0](SECURITY_REVIEW.md), atualizada pelo plano e alterações desta versão.

## Veredicto

**PASS: nenhum Critical/High identificado.** A release normal/latest não é uma certificação de produção: hardware ainda não validado e assinatura debug efémera mantida, com riscos médios documentados.

## Pedido e fronteiras

O dono pediu explicitamente apagar o ecrã sem bloquear e nunca lançar/trazer uma aplicação para a frente. Ativos novos: política persistente de keyguard e proteção física do tablet. Só o utilizador local/Device Owner pode optar pela gestão dessa política. MQTT continua sem operações de configuração, credenciais ou keyguard: ON/OFF controla apenas o ecrã através da mesma validação.

## Verificações e provas

- `KeyguardPolicy.kt`: confirma ausência de credenciais, autoridade e resultado da API de dono; novo check imediatamente antes do mecanismo de apagar. Recusa/falha → não chama `lockNow()`. Nunca usa resetPassword/remoção de PIN. 19 testes de sucesso/falha, PIN, revogação, reposição e recuperação.
- `AppSettings.kt`: opção ligada por omissão apenas quando Device Owner; preferências e marcador de alteração cifrados. Marcador guardado com commit síncrono antes da API e limpo só depois de reposição confirmada.
- UI/serviço/receiver: restauração ao parar/desativar/opção OFF, no teardown e na próxima abertura/boot com a função desligada. Falha de reposição mantém registo e aviso, sem alegar sucesso.
- `KeyguardDismissFallback.kt`: só Activity própria já existente/resumed, WeakReference e detach ao sair; recusa keyguard seguro. Não inicia atividades nem usa APIs de ocultação sobre outra app. O fallback não contorna PIN nem força prompts de credenciais.
- Manifest: nenhuma nova Activity/permissão/componente exportado; apenas launcher e receiver admin já protegido. Removido até o lançamento manual de definições de admin: o utilizador configura-o no Android, sem a app emitir startActivity.
- 4 testes de contrato impedem regressão de lançamentos/reordenação de tarefas, Activity auxiliar de wake, mudanças à barra de estado e APIs de reset de credenciais.
- TLS, validação MQTT, armazenamento de credenciais, exclusões backup/D2D e flags de privacidade inalterados. Nenhum segredo, nome de tablet ou endereço pessoal adicionado.
- CI read-only para PR, ações SHA-pinned, permissões de release limitadas ao job por tag, validação de ancestralidade main e build/testes/lint antes do upload. `--latest` remove apenas a classificação pré-release para a versão pedida; não aumenta permissões.
- OSV reexecutado: 38 dependências runtime, 0 advisories; lint 0 erros. Não há dependências novas.

## Riscos acompanhados

- **K-01 — Medium — proteção física reduzida (funcionalidade pedida).** Enquanto a gestão está ativa, um tablet dedicado não tem keyguard. O acesso físico expõe a app de painel já aberta. Mitigação: opção explícita/visível e nota clara, apenas sem credenciais, reposição ao parar e uso em local controlado. Não remove PIN/password nem instala novas credenciais.
- **K-02 — Medium — persistência se o processo morrer sem callbacks.** Política DPM pode continuar ativa após crash/force-stop. Não é possível garantir cleanup no instante da morte do processo. Mitigação: marcador cifrado write-ahead, reposição verificada/idempotente ao parar/próxima abertura ou boot desligado; instruções visíveis para reabrir e Parar já. Se deixar de ser dono, preserva a falha para intervenção, não mente sobre a restauração. Testes cobrem falha e recuperação; OEM permanece por validar.
- **K-03 — Low — modo administrador não é equivalente a dono.** Sem dono, com outra app à frente, não se abre helper para requestDismissKeyguard: requer bloqueio Android Nenhum. Isto é uma limitação explicitamente documentada, não uma tentativa de ultrapassar BAL/keyguard.
- Mantêm-se **R-01/R-02 Medium** da análise base: APK debug-signed/efémero e MQTT TCP sem TLS opt-in; respetivas mitigações e avisos permanecem no README/release notes. Mudar a classificação para release normal não remove esses riscos.

Não foram executados ataques nem alterações em dispositivos de terceiros. As provas são locais/JVM/inspeção de APK e consulta read-only OSV; o checklist físico é obrigatório para confirmar o contrato no tablet real.
