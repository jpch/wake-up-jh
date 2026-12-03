# Revisão de segurança — v0.1.0

Data: 08-11-2026 (Europe/Lisbon). Revisão manual do código, manifest, dependências runtime resolvidas, CI e configuração de release; efetuada antes do merge/release.

## Veredicto

**PASS para pré-release de validação: nenhum Critical/High identificado; não certifica utilização em produção.** Riscos médios deliberados estão descritos abaixo, desligados por omissão ou limitados ao protótipo. Sem alterações a definições GitHub de conta/repositórios nem criação de segredos.

## Modelo de ameaça

Ativos: privacidade dos frames, credenciais MQTT, integridade dos comandos de ecrã, disponibilidade do painel e APK. Fronteiras: câmara/Android → processo; utilizador físico → definições; rede/broker escolhido → MQTT; PR → runner; tag em main → publicação.

Entradas analisadas: launcher, broadcasts de arranque/admin, buffer YUV, host/porta/nome/password MQTT, mensagens MQTT, dependências Maven, ações e shell de CI. Não existem endpoints HTTP, WebView, SQL, importação de ficheiros, desserialização arbitrária nem checkout/pagamentos.

## Controlos verificados

| Área | Evidência / resultado |
| --- | --- |
| Componentes exportados | `AndroidManifest.xml`: serviço e boot privados; launcher apenas abre UI, sem extras de configuração; admin só aceita chamadas protegidas por `BIND_DEVICE_ADMIN`. PendingIntents imutáveis. |
| Câmara | Só frontal com permissão runtime e FGS camera; grelha em memória; frames fechados em `finally`; nenhuma API de gravação/transmissão de imagem/áudio. |
| Credenciais | `AppSettings.kt`: EncryptedSharedPreferences AES256-SIV/GCM, chave MasterKey AES256-GCM no Keystore. Sem credenciais no código/logs. `MemoryPersistence` para MQTT, não grava payloads em disco. |
| Backup/transferência | `allowBackup=false`, `fullBackupContent=false`, `data_extraction_rules.xml` exclui dados de cloud e D2D. Corrigida omissão das regras modernas observada no lint. |
| UI | `SettingsActivity.kt`: `FLAG_SECURE`, password mascarada, sem autofill nem serialização de campos no estado da Activity. Sem PIN por pedido explícito; exige confiança no acesso físico. |
| MQTT/TLS | Desligado de origem; TLS ligado por omissão, CA do sistema + verificação explícita de hostname; sem TrustManager permissivo, sem ignorar certificados. Host validado sem esquema, porta, caminho ou userinfo. |
| Comandos | `MqttInput.kt`: apenas ON/OFF exatos até 16 bytes; rejeita retained (evita replay de comando antigo após reconnect). 5 testes de validação, incluindo payloads e URI injection. Broker é fronteira de confiança, ACL necessária. |
| Disponibilidade | Timer monotónico, backpressure, ~1 análise/s, wake locks delimitados/libertados no stop. Falha MQTT não trava a câmara. Retry inicial 10s e reconnect com backoff do cliente. |
| Android 17 | `ACCESS_LOCAL_NETWORK` só pedida quando MQTT ativado; sem pedir localização/Bluetooth/microfone/armazenamento. Boot API35+ usa notificação, não tipos FGS falsos para contornar restrições. |
| CI | Checkout sem persistência de credenciais; ações com SHA imutável; PR só contents:read e sem secrets; timeout 20min. Sem pull_request_target e sem interpolar inputs externos diretamente no shell. |
| Release | Escrita contents só no job de publicação por tag; tag validada por regex e ancestralidade em main; testes/lint repetidos antes da publicação. GH_TOKEN só exposto ao passo gh. SHA-256 publicado ao lado do APK. |
| Identidade e dados | Config git local: apenas a identidade noreply aprovada; nenhum endereço pessoal ou configuração real de tablet/broker incluído. Nenhuma chave de assinatura no repo. |

## Dependências / supply chain

- Versões exatas no Gradle; wrapper 9.4.1 com `distributionSha256Sum` oficial e distribuição verificada localmente.
- `./gradlew :app:dependencyInventory` exporta os artefactos runtime; `python3 scripts/audit_dependencies.py` consulta a API pública OSV sem credenciais.
- Resultado da execução final: **38 artefactos Maven analisados, 0 advisories conhecidos devolvidos**. Isto não exclui vulnerabilidades desconhecidas ou não indexadas; não inclui uma análise de todas as dependências transitivas das ferramentas de build.
- Paho Java 1.2.5 não está na gama vulnerável a CVE-2019-11777 (<1.2.1); não confundir com advisories do cliente Paho Go. TLS usa verificação de hostname explícita.
- Lint: 0 erros. Avisos restantes de atualização/estilo/tradução, sem alertas de segurança bloqueantes.

## Riscos acompanhados (não produção)

- **R-01 — Medium — assinatura/debug de protótipo** (`release.yml`, build debug): APK é debuggable e a chave do runner é efémera. Atacante com acesso de depuração autorizado ao tablet pode inspecionar dados do processo; updates podem exigir reinstalação/reset em modo dono. Mitigação atual: pré-release, tablet dedicado, depuração USB só durante instalação; remover autorizações/depuração depois. **Gate para produção:** chave estável de release guardada em segredo autorizado, build não-debuggable e plano de atualizações. Nenhum segredo foi criado.
- **R-02 — Medium — MQTT sem TLS opt-in** (`MqttBridge.kt`, toggle TLS): em modo TCP explicitamente escolhido, atacante da LAN pode observar credenciais ou injetar comandos. Mitigação: TLS por omissão, aviso visível e README, LAN confiável e ACL por tablet. A política HTTP `usesCleartextTraffic=false` não bloqueia sockets MQTT; não é apresentada como proteção para TCP. Usar TLS em qualquer rede não isolada.
- **R-03 — Low — dependência de armazenamento descontinuada** (`AppSettings.kt`): `security-crypto` 1.1.0 foi descontinuada pelo AndroidX, usada por requisito. Sem advisory OSV nesta execução. Acompanhar migração para Keystore direto antes de evolução de longo prazo.
- **R-04 — Low — acesso físico às definições** (`SettingsActivity.kt`): sem PIN, tal como pedido. Quem desbloquear o tablet pode alterar configuração/desativar deteção. Sem expor comandos de limpeza ou administração remota.
- **R-05 — Info — compatibilidade/consumo**: CPU/câmara continuam ativos e podem aquecer; OEM pode suspender câmara ao apagar; keyguard pode exigir desbloqueio; API35+ exige retoma manual ao arrancar. README/checklist obrigatório antes de operação autónoma.

Nenhum teste de ataque foi dirigido a sistemas de terceiros. Provas locais: testes unitários de entradas/estados, inspeção de manifest/APK e assinatura, inventário OSV e pesquisa de código/credenciais. Hardware, HA real e comportamento TLS no tablet permanecem fora da evidência automática.

## v0.1.6

MQTT removed: no network permissions, no Paho dependency, no broker credentials stored (old values purged on start). R-02 and the MQTT rows above no longer apply.

## v0.1.7 — camera stream, microphone, network

Developer self-assessment, to be confirmed by the independent security review before merge. New attack surface: an opt-in RTSP server on the LAN and an opt-in microphone level. Both are off by default.

### Network rationale

`android.permission.INTERNET` is re-added only so the RTSP server can accept viewers (Home Assistant / go2rtc). `ACCESS_LOCAL_NETWORK` is required by Android 17 for apps targeting API 37 to accept LAN connections; it is requested only when the stream is turned on. The app never opens outbound connections: no MQTT, okhttp, `HttpURLConnection`, URL APIs, telemetry or UDP. `usesCleartextTraffic=false` stays (it governs HTTP stacks; the RTSP server uses raw TCP and is covered by the controls below).

### Controls

| Area | Control |
| --- | --- |
| Exposure | Stream off by default; refuses to start without a valid user and password; port 8554, path `/motionwake` only (404 otherwise). Notification title/text say the stream is on; Android's camera indicator stays. |
| Peer filter | `LanAddress`: RFC 1918, loopback, IPv4/IPv6 link-local, IPv6 ULA (and IPv4-mapped forms). Any other peer is closed in the accept loop before a byte is read or written. |
| Authentication | RTSP Digest (MD5, RFC 2617 without qop) on every method except `OPTIONS`; per-connection random nonce (SecureRandom); constant-time comparisons; no Basic (no password on the wire); 3 failures close the connection after a 1 s delay. |
| Protocol | Own minimal server (`RtspServer.kt`, `RtspProtocol.kt`): request head ≤ 8 KiB, body ≤ 4 KiB, 15 s handshake timeout, ≤ 4 connections, `SETUP` before `PLAY`, RTP only interleaved on the TCP connection (UDP → 461, so no datagrams to client-chosen ports). Per-viewer queue bounded to 30 frames; a slow viewer is dropped to the next key frame. |
| Credentials | EncryptedSharedPreferences (Android Keystore AES-256); `allowBackup=false`, `fullBackupContent=false`, data extraction rules exclude cloud and device transfer. URL-safe character set, 8–64 character password. Password field masked, no autofill, not saved in instance state; settings and its dialogs use `FLAG_SECURE`. The URL shown in settings masks the password. The server never logs. |
| Microphone | Off by default; `RECORD_AUDIO` + FGS type `microphone`, only while the app is visible (Android 14+); falls back to camera only. `SoundDetector` reads PCM into one reused buffer, reduces it to a dBFS number, clears the buffer on stop. No recorder, file, encoder or network path (contract test). |
| Camera | Preview for calibration only inside settings (no overlay). Stream frames go from CameraX `Preview` → MediaCodec input surface → RTP; nothing is written to disk. |
| Supply chain | RootEncoder `encoder` and `common` 2.8.1 (Apache-2.0) from JitPack, restricted with `exclusiveContent` to the `com.github.pedroSG94.RootEncoder` group; the build fails unless both AARs match pinned SHA-256 values. Ktor (used only by RootEncoder's client sockets, never loaded) is excluded. The RootEncoder RTSP-Server plugin (1.4.3) was **not** used: it only checks auth on `DESCRIBE` (a client can `SETUP`/`PLAY` without credentials), uses Basic auth with `==`, has no pre-read peer filter, ignores the path and logs requests. OSV query at build time: 56 runtime artifacts, 0 advisories. |
| Unchanged | No device admin, `lockNow`, accessibility, keyguard dismiss or PIN bypass; overlay contract unchanged (fade, `OPAQUE`, not focusable, touch consumed). |

### Residual risks

- **R-06 — Medium — unencrypted video on the LAN.** RTSP over TCP is cleartext; anyone who can sniff the LAN can watch an active stream (Digest protects the password, not the video). Mitigation: off by default, LAN-only peers, documented "trusted network only, never port-forward". RTSPS/SRTP not available in go2rtc's simple path without more dependencies.
- **R-07 — Low — Digest MD5.** MD5 Digest is weak against offline guessing if a challenge/response is captured on the LAN. Mitigation: password length ≥ 8 from a 66-character set; recommend 16+ random characters.
- **R-08 — Low — LAN denial of service.** A LAN host can hold the 4 connection slots for up to 15 s each. Impact limited to the stream.
- **R-09 — Info — address spoofing.** The allow-list trusts the TCP peer address; a spoofed source cannot complete the TCP handshake, but a router that NATs Internet traffic to a private address (port forward) would bypass it. Documented: never forward port 8554.
- **R-10 — Info — JitPack.** Builds artifacts from the upstream tag; mitigated by exact version and SHA-256 pinning.
