# Plano técnico e critérios de aceitação

## Objetivo
Utilitário Kotlin local, privado, sem fotografias nem telemetria, que analisa a câmara frontal e controla apenas o ecrã. A aplicação aberta (por exemplo Home Assistant) não é substituída. MQTT é opcional e começa desligado.

Toolchain final: minSdk 26, target/compileSdk 37 (Android 17), AGP 9.2.0/Kotlin integrado, Gradle 9.4.1; permissão de rede local apenas quando MQTT ativado.

## Etapas
1. Núcleo puro: diferença de luminância e máquina de estados, com testes de limiares, relógio e comandos.
2. Android: definições cifradas, permissões, serviço camera em primeiro plano, administrador/dono do dispositivo e arranque seguro.
3. MQTT: descoberta HA, identidade persistente por instalação, TLS, LWT, comandos limitados ON/OFF.
4. QA: testes JVM, lint e APK; revisão de correção e segurança; PR; merge só com CI verde; release de protótipo.

## Riscos e fronteiras de confiança
- O fabricante pode suspender a câmara com ecrã apagado: a validação física é obrigatória antes de declarar compatibilidade.
- Android moderno limita o arranque de serviços camera após BOOT_COMPLETED. Usar notificação para retoma manual quando não for permitido, nunca um serviço falso para contornar o SO.
- lockNow requer administrador ativo; um código de bloqueio pode impedir ver a app anterior. Recomenda-se tablet dedicado sem PIN de bloqueio.
- Credenciais MQTT só no Keystore/EncryptedSharedPreferences; nenhum certificado inseguro. MQTT sem TLS só por escolha explícita numa LAN de confiança; o broker deve aplicar ACL.
- Entradas: launcher público (sem configuração por extras), receiver admin protegido por BIND_DEVICE_ADMIN, boot do SO, frames da câmara, broker MQTT e CI.
- Não fazer checkout/pagamentos nem alterar outras definições GitHub.

## Aceitação
- Sem HA/broker a função local mantém-se operacional; falha MQTT não bloqueia a câmara.
- Movimento forte acende; movimento mais pequeno renova; ausência por 30s (configurável) apaga. Brilho não é alterado.
- Ícone abre definições sem PIN. Desativar liberta câmara e wake locks.
- CI executa assembleDebug, testDebugUnitTest e lintDebug. Revisão Critical/High limpa antes da release.
- Checklist de dispositivo real e limitações explícitas no README; não alegar teste de hardware sem tablet.
