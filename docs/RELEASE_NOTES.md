## v0.1.3 — assinatura fixa para atualizações estáveis

- APK release não depurável, assinado com uma chave fixa RSA 4096 (CN genérico, validade 40 anos); impressão digital pública do certificado no README.
- Segredos apenas no passo de assinatura de tags em main; nenhum segredo em PRs/forks. Keystore temporária privada e eliminada no fim, sem passwords em argumentos/logs/repositório.
- Testes/lint anteriores à exposição da chave; build assinado offline, sem daemon/caches de configuração/build. Publicação bloqueada se assinatura, certificado, pacote, versão ou estado não depurável não corresponderem.
- APK `wake-up-jh-v0.1.3.apk` e checksum SHA-256; release normal/latest, não pré-release.
- **Esta migração ainda exige desinstalar a versão debug anterior uma vez** (perde definições/identidade MQTT; revogar Administrador; como Dono pode ser necessária reposição de fábrica). As atualizações futuras com esta chave instalam por cima e preservam dados. Consultar README antes de remover.
- Funcionalidades v0.1.2 preservadas: ativação manual de administrador, atalho de definições restritas, ecrã apagado sem keyguard e sem abrir/trazer apps para a frente. Compatibilidade física da câmara/tablet continua por validar.
