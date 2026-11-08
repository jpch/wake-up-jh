# Plano v0.1.4 — ecrã preto, sem administração

## Objetivo e âmbito aprovado
Substituir suspensão real por sobreposição preta e brilho mínimo apenas nessa janela; manter ecrã ligado com qualquer app à frente, consumir o toque de despertar, manter deteção/MQTT/autostart e assinatura fixa. Retirar administração/dono na mesma versão.

## Tarefas / critérios
1. Migração pura testável: restaurar keyguard antes de remover dono; retirar admin, confirmar/repetir falhas; manter receiver vazio só para compatibilidade.
2. Overlay opaco não focável, máximo layout permitido e recortes; toque consumido até fim, sem lançar Activity. Nenhuma escrita de brilho global.
3. Locks pertencem ao serviço, não ao movimento/Activity: renovação limitada, remoção garantida na paragem; respeitar bloqueio físico/PIN.
4. UI PT-PT: consentimento de sobreposição, ajuda restrições e bateria; manter restantes configurações. Câmara ocupada aguarda/retoma sem forçar prioridade.
5. QA: JVM/migração/keep-on/contratos, testes Python, build debug/release e lint; revisão de segurança e auditoria OSV. Sem fingir ensaio físico.
6. PR e CI; só depois merge/tag via workflow existente e verificação cert/checksum.

## Limites identificados antes da release
TYPE_APPLICATION_OVERLAY é abaixo das barras/janelas críticas; flags de layout não dão permissão para as tapar. A cobertura integral pedida não é universalmente realizável sem outra arquitetura. Implementar máximo permitido e documentar claramente, sem acrescentar privilégios. Overrides de brilho, lock legado e competição de câmara precisam de validação física. Não garantir desbloqueio nem sobrevivência a force-stop/políticas.

## Ameaças
Sobreposição pode tapar conteúdo (negação visual): touch exit, permissão explícita, notificação, sem input passthrough. Entrada MQTT deve continuar limitada/autenticada pelo broker e TLS. Receiver antigo não pode conceder novas capacidades. Migração não pode deixar keyguard desativado depois de perder autoridade. Compilação assinada não deve expor chaves.
