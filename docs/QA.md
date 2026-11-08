# QA — v0.1.0

Data: 08-11-2026 (Europe/Lisbon). Execução local em `/workspace/wake-up-jh`, sem agentes cloud.

## Resultados automáticos

Toolchain final: JDK 17, AGP 9.2.0 com Kotlin integrado, Gradle 9.4.1 (SHA-256 oficial verificado), SDK/target 37, minSdk 26, Build Tools 37.0.0.

- `assembleDebug`: **PASS**; APK `app/build/outputs/apk/debug/app-debug.apk`.
- `testDebugUnitTest`: **29 testes, 0 falhas, 0 erros** (8 detetor, 16 estados/temporizador, 5 validação MQTT).
- `lintDebug`: **PASS**, 0 erros, 24 avisos não bloqueantes: atualização de versões (5), preferência de estilo KTX (12), extração/formatação de texto para futura tradução (7). Sem baseline nem supressão de erros.
- Metadados do APK via `aapt`: pacote `app.wakeupjh`, versão 0.1.0/1, minSdk 26, targetSdk 37, ABIs arm64-v8a/armeabi-v7a/x86/x86_64.
- `apksigner verify --verbose`: **PASS**, assinatura APK v2, chave debug local (a release usa a chave debug efémera do runner).
- Inventário runtime e consulta OSV: **38 artefactos, 0 advisories devolvidos**. Ver `scripts/audit_dependencies.py` e revisão de segurança.
- `git diff --check`: **PASS**. Pesquisa do código/documentação sem endereços pessoais; sem chaves/ficheiros de credenciais.

Os testes cobrem warm-up, cópia dos frames, luma unsigned, ruído, limiares exatos, mudança de resolução, dois níveis de movimento, presença contínua, renovação e expiração do prazo, ecrã manual, comandos MQTT, perda de frames, entradas inválidas e rejeição de comandos retidos/injeção de URI.

## Defeitos encontrados e corrigidos

- Shadowing de `TextView.layout` nas construções da interface Kotlin: renomeado o contentor.
- Manifest implicava câmara traseira por omissão: declaradas features traseira/autofocus opcionais e frontal obrigatória.
- Regras modernas de transferência/backup em falta: exclusão explícita de todos os dados da app.
- Repetição de falha de primeira ligação MQTT: retry agendado de 10s fora da thread da câmara; reconexão de ligações estabelecidas pelo cliente.
- Wake lock parcial: renovação preventiva a cada 5 minutos com prazo de 10 minutos, para evitar uma janela de suspensão ao expirar. Libertação no stop mantida.
- CI: setup-android v3 tentava instalar o pacote legado `tools`, já indisponível. Atualizado para v4/Node24; checkout/setup-java para v5, todos fixados por SHA.
- SDK inicialmente 36: atualizado para Android 17/API 37 e adicionada permissão de rede local pedida apenas para MQTT.

## Revisão de código

**APPROVE para protótipo**, sujeito a CI verde. O estado usa relógio monotónico e expira mesmo se deixarem de chegar frames. CameraX fecha cada ImageProxy em `finally`; frames e análise limitados; cliente MQTT não bloqueia a deteção. Parar liberta câmara/wake locks e publica offline quando possível. Não há lançamento de atividade ao acender nem alterações ao brilho. Identidade MQTT não colide com nomes repetidos.

## Limites da evidência

`adb devices` não apresentou dispositivos. **Não houve teste físico nem teste de integração com HA/broker real.** Câmara com ecrã apagado, despertar, `lockNow()`, políticas de boot/Keystore e estabilidade de 24h continuam por validar no tablet pelo checklist do README. As permissões/sistemas OEM não se comprovam com testes JVM. O produto só deve passar de protótipo após essa validação.

A CI GitHub repete build, os 29 testes e lint antes do merge e da release; os URLs/estados efetivos constam do PR e dos checks do commit, não são inferidos destes testes locais.
