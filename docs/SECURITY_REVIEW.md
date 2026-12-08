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
| Peer filter | `LanAddress`: RFC 1918, IPv4/IPv6 link-local, IPv6 ULA (and IPv4-mapped forms). Loopback is refused in production (it would only admit other apps on the device; tests inject a policy that allows it). The accepted socket's local address must also belong to a `wlan*`/`swlan*`/`ap*`/`eth*` interface, so a connection arriving over mobile data, VPN or Wi-Fi Direct is refused. A peer outside the policy, or one currently locked out, is closed in `admit()` before a byte is read or written. |
| Authentication | RTSP Digest (MD5, RFC 2617 without qop) on every method except `OPTIONS`; per-connection random nonce (SecureRandom); constant-time comparisons; no Basic (no password on the wire). The Digest `uri` must match the request URI after normalisation (scheme/host case, trailing slash, query) so a captured response cannot be reused for another resource. Each failed attempt waits 1 s; 3 failures (or 3 challenges without credentials) close the connection. Failures are also counted per peer address (5 failures lock the address for 30 s, doubling to 15 min) and globally (20 in 60 s lock out everyone except peers that authenticated in the last 10 min for 60 s); both tables are bounded (128 peers, LRU). A connection that reaches the pre-auth deadline counts as a failure. |
| Protocol | Own minimal server (`RtspServer.kt`, `RtspProtocol.kt`): request head ≤ 8 KiB, body ≤ 4 KiB, request line/headers must be printable ASCII (CR, NUL and other control characters get 400), `Content-Base` is built from the server's own address, an absolute 10 s deadline from accept to authenticated `PLAY` enforced by a reaper thread (a trickling peer cannot extend it; a playing viewer is exempt), at most 2 unauthenticated connections (1 per peer) and, separately, 4 authenticated ones (a full table answers 503), at most 2 pre-auth `OPTIONS`, interleaved `$` frames refused before `PLAY`, `SETUP` before `PLAY`, RTP only interleaved on the TCP connection (UDP → 461, so no datagrams to client-chosen ports). Per-viewer queue bounded to 30 frames; a slow viewer is dropped to the next key frame. |
| Credentials | EncryptedSharedPreferences (Android Keystore AES-256); `allowBackup=false`, `fullBackupContent=false`, data extraction rules exclude cloud and device transfer. URL-safe character set, 12–64 character password (≥ 6 distinct characters, no long repeats or ascending/descending runs, no common words, must not contain the user name); **Gerar** produces 20 characters from `SecureRandom` and shows them once so they can be copied into go2rtc, otherwise the field stays masked. Password field masked, no autofill, not saved in instance state; settings and its dialogs use `FLAG_SECURE`. The URL shown in settings masks the password. The server never logs. |
| Microphone | Off by default; `RECORD_AUDIO` + FGS type `microphone`, only while the app is visible (Android 14+); falls back to camera only. `SoundDetector` reads PCM into one reused buffer, reduces it to a dBFS number, clears the buffer on stop. No recorder, file, encoder or network path (contract test). |
| Camera | Preview for calibration only inside settings (no overlay). Stream frames go from CameraX `Preview` → MediaCodec input surface → RTP; nothing is written to disk. |
| Supply chain | RootEncoder `encoder` and `common` 2.8.1 (Apache-2.0) from JitPack, restricted with `exclusiveContent` to the `com.github.pedroSG94.RootEncoder` group; the build fails unless both AARs match pinned SHA-256 values. Ktor (used only by RootEncoder's client sockets, never loaded) is excluded. The RootEncoder RTSP-Server plugin (1.4.3) was **not** used: it only checks auth on `DESCRIBE` (a client can `SETUP`/`PLAY` without credentials), uses Basic auth with `==`, has no pre-read peer filter, ignores the path and logs requests. OSV query at build time: 56 runtime artifacts, 0 advisories. |
| Shrinking | The release build uses R8 (`isMinifyEnabled`, no renaming, `proguard-rules.pro`). The shipped dex has no `com/pedro/common/socket/*`, no `MicrophoneManager` and no Ktor classes; `scripts/verify_release_apk.py --dexdump` fails the release workflow if any of them reappears. R8 was verified by building and inspecting the APK; it could not be exercised on a device (no emulator on the build host), so Tink/EncryptedSharedPreferences and CameraX under R8 need a smoke test on the tablet before publishing. |
| Unchanged | No device admin, `lockNow`, accessibility, keyguard dismiss or PIN bypass; overlay contract unchanged (fade, `OPAQUE`, not focusable, touch consumed). |

### Residual risks

- **R-06 — Medium — unencrypted video on the LAN.** RTSP over TCP is cleartext; anyone who can sniff the LAN can watch an active stream (Digest protects the password, not the video). Mitigation: off by default, LAN-only peers, documented "trusted network only, never port-forward". RTSPS/SRTP not available in go2rtc's simple path without more dependencies.
- **R-07 — Low — Digest MD5.** MD5 Digest is weak against offline guessing if a challenge/response is captured on the LAN. Mitigation: password length ≥ 12 with weak/trivial values refused, **Gerar** for 20 random characters, per-peer and global back-off against online guessing.
- **R-08 — Low — LAN denial of service (corrected).** The first version claimed a 15 s handshake timeout and 4 slots; the review showed a LAN host could hold all 4 slots indefinitely before authenticating (the socket timeout reset on every byte) and so starve the real viewer (M-1). Now: absolute 10 s deadline to authenticated `PLAY` regardless of traffic, at most 2 unauthenticated connections (1 per peer) with a separate pool of 4 authenticated viewers, at most 2 pre-auth `OPTIONS`, no `$` frames before `PLAY`, and deadline expiries count as strikes towards the per-peer lock-out. Residual: a LAN host can still keep refreshing its 1 unauthenticated slot, or trigger lock-outs of its own address, and several hosts together can fill the 2 pre-auth slots, so a viewer may need to retry; an already authenticated viewer is not affected. Impact limited to the stream.
- **R-09 — Info — address spoofing.** The allow-list trusts the TCP peer address; a spoofed source cannot complete the TCP handshake, but a router that NATs Internet traffic to a private address (port forward) would bypass it. Documented: never forward port 8554.
- **R-10 — Info — JitPack.** Builds artifacts from the upstream tag; mitigated by exact version and SHA-256 pinning.

### Review findings fixed (v0.1.7 follow-up)

| Finding | Fix |
| --- | --- |
| M-1 / CR-1 slot exhaustion | Absolute pre-auth deadline, separate unauthenticated/authenticated caps, pre-auth `OPTIONS` limit, `$` frames refused before `PLAY` (R-08 above). Regression tests port the reviewer's PoC. |
| M-2 weak passwords, no cross-connection limit | `AuthThrottle` (per-peer and global, bounded memory), minimum 12 characters with a trivial-password filter, **Gerar** button. |
| CR-2 RTP timestamps backwards | `MonotonicTimestamps` in the server: when the encoder clock jumps back the offset is raised so the stream continues one frame after the last timestamp. |
| Digest uri unbound | `RtspAuth.verify` compares the `uri` with the request URI. |
| Control characters / `Content-Base` | `RtspProtocol.parse` rejects anything outside printable ASCII and tab; `Content-Base` is built from the server's local address. |
| Encoder stop under lock / key frame on server thread | `StreamEncoder` holds the encoder in an `AtomicReference`; stop happens outside any lock, key-frame requests are posted to its executor. |
| Server `running` after failure | Socket handoff with `compareAndSet` after the bind timeout; if the accept loop dies by itself the server reports it and the service shows "Stream parou" in the notification and status. |
| L-3 interface | Only Wi-Fi/hotspot/Ethernet local addresses are served. |
| L-4 loopback | Dropped in release builds (it only admitted other apps on the device, which are not the Home Assistant host); tests use an injected policy. go2rtc runs on another machine, so nothing is lost. |
| R8 | Enabled for release, see "Shrinking" above. |
| Nits | `Manifest.permission.ACCESS_LOCAL_NETWORK`; unused `isTrackUri` removed; all `Transport` options scanned for `interleaved`; `ssrc` returned in `SETUP`; `AppSettings.streamPassword` is validated with the current user name, as in the UI. |
| N-1 stalled-viewer reaper | Stall is measured from the last successful socket write, and only after the per-viewer queue has overflowed. A successful `offer` (for example a later key frame after the queue was cleared) no longer resets the timer. |
| N-2 trusted expiry / lockout level | `AuthThrottle.refresh` updates the trusted timestamp while a viewer is playing. The per-IP lock-out level halves after 15 minutes without failures. |
| N-3 pre-auth slot reuse | `close()` removes the client from the cap tables before closing the socket, so a reconnect from the same address is not refused for a stale holder. The 1-unauthenticated-connection-per-IP cap is kept (a single host must not fill the 2-slot pre-auth pool) and documented in GO2RTC.md. |

## v0.1.8 — sound debug, auto-start switch, open another app

Developer self-assessment. The independent security review of `bdff7a9` returned **PASS** (no Critical, High or Medium); its findings and the independent code review's findings are tracked below. See `docs/PLAN-0.1.8.md` for the design and the background-activity-launch research.

| New surface | Notes |
|---|---|
| `<queries>` MAIN/LAUNCHER intent | Lets the picker list apps that have a launcher icon. Intent-scoped; no `QUERY_ALL_PACKAGES`. The list is shown in the picker only; it is not stored, logged or sent. Only the chosen package name is stored (encrypted settings). |
| Launching another app | Input is only `AppSettings.launchAppPackage`, validated at storage (well-formed name, not this app) and again at launch (`LaunchTarget.validate`: has a launcher activity now, not this app). The component comes from the system's MAIN/LAUNCHER query for exactly that package; flags `NEW_TASK` and `RESET_TASK_IF_NEEDED`; no extras, data or action from any inbound intent; `BootReceiver` stays non-exported; no new exported component. One `startActivity` call, asserted by `ForegroundTaskContractTest`. |
| Trigger | `ACTION_BOOT_COMPLETED` only, when auto-start and detection are on. Not on `MY_PACKAGE_REPLACED`, not on wake, not from the service. Pure rule in `BootPolicy`, unit tested. |
| Overlay permission | `SYSTEM_ALERT_WINDOW` is already declared and already required by the black screen. It is also the user-granted exemption that lets a receiver start an activity on Android 10+. Nothing is added to the manifest. When granted, a 1x1, not-touchable, not-focusable overlay window lives about 3 s around the launch, so the app also counts as having a visible overlay on releases that require one. Without the permission the plain start is tried and may be dropped silently. |
| Failure handling | Blocked, missing or revoked target: no crash, one non-sensitive log line with no package name, the receiver finishes. |
| Package swap | Fixed by L-1: the chosen app's signing-certificate SHA-256 is pinned when it is picked and checked before every launch. |
| Sound debug | Superseded by the redesign below: settings never opens the microphone; it mirrors the service detector's in-memory level. `MicrophoneManager` is still absent from the release dex (checked by `verify_release_apk.py`). |
| Unchanged | No device admin, `lockNow`, accessibility service, keyguard dismiss or PIN bypass; `INTERNET` only for the RTSP server; `allowBackup=false`; encrypted credentials; R8 checks. |

Not verified on a device: the boot-time launch on Android 10–17 (overlay exemption behaviour is from the platform documentation), the overlay visibility timing (300 ms before the start), and the microphone hand-over between the service and settings.

### Review findings (independent security review: PASS; independent code review: APPROVE)

| Id | Finding | Status |
|---|---|---|
| L-1 (security) | Package squatting: another app installed under the chosen package name would be launched. | **Fixed.** When an app is picked, the SHA-256 of its signing certificates is stored next to `launchAppPackage` in the same encrypted prefs (one commit). API 28+: `GET_SIGNING_CERTIFICATES`, using the rotation lineage for single-signer apps and the current signers for multi-signer apps; API 26–27: `GET_SIGNATURES`. Before the boot launch and before "Abrir agora", every pinned certificate must still be among the package's current signers or lineage (`CertPin.matches`). A changed signer gives the PT-PT status "A app mudou · escolha-a de novo"; a choice without a pin (made by a pre-fix build) is "Sem verificação da assinatura" and is not launched. Unit tests in `CertPinTest`. |
| L-2 (security) | `BootReceiver` returned early when auto-start was off, before `LegacyAdminCleanup.run`. | **Fixed.** The cleanup runs on every boot/update broadcast, before the auto-start decision, as in v0.1.7. Contract test `BootCleanupOrderContractTest`. |
| L-3 (security) | Choice dialogs did not filter touches when obscured. | **Fixed.** `show()` sets `dialog.window?.decorView?.filterTouchesWhenObscured = true` for every dialog, including the app picker. Contract test. |
| I-1 (security) | The delayed launch in `AppLauncher` could throw and leave the overlay. | **Fixed.** Each attempt is wrapped in try/catch/finally; the overlay is removed and `onDone` runs exactly once on every path. |
| I-2, I-3 (security) | Info findings. | **Accepted** as Info; no change. |
| M1 (code) | Boot launch could be dropped silently; no retry, no feedback. | **Fixed.** Two attempts, the second only if the first reported failure. (Historical: the boot overlay used for this was removed; the launch now runs from `BootStartActivity`, with the second attempt 1 s later and `finish()` 0.5 s after the last attempt.) `RuntimeStatus.bootLaunch` records REQUESTED/FAILED and settings shows "Última abertura no arranque". Android can drop a start without an error, so "REQUESTED" is not proof the app came to the front; the status is in memory only and is lost if the process dies. |
| M2 (code) | Microphone hand-off logic not isolated; `resolve` passed a fabricated launchable set. | **Fixed.** the hand-off logic was isolated in a pure function with unit tests (both since removed by the always-open microphone redesign); `resolve` validates against the real result of the package-scoped launcher lookup. |
| Lows (code) | Switch summary wording; dead debug detector; prefs read every tick; service started the microphone while settings was open; picker shown after the activity stopped. | **Fixed.** "reiniciar ou atualizar"; `SoundDetector.isRunning`, a dead debug detector is dropped and reported; sound preferences cached in settings and service; `startSound` defers while settings is open (resumed on close); picker shown only if lifecycle is at least STARTED. |
| Nits (code) | Debug detector carried a sensitivity argument; double `queryIntentActivities`. | **Fixed.** Level-only constructor; one lookup returns component and label. |

### Security delta at `9d35d89` (PASS, two new Lows)

| Id | Finding | Status |
|---|---|---|
| L-4 | In the `if (started)` branch of `onStartCommand`, a repeated start request re-read the sound preference but did not reconcile the running detector. | **Fixed.** `reconcileSoundOnRepeatedStart()` uses the pure a pure reconcile function (since replaced by `SoundReconcile`): a running detector is stopped when sound was switched off or the microphone is no longer allowed; a wanted detector is started when settings is closed. (Superseded by the redesign below: there is no settings-driven pause any more; the microphone type is only requested while `SettingsActivity` is visible.) Unit tests in `SoundReconcileTest`; contract test `SoundOwnershipContractTest`. |
| L-5 | Up to 1 s in which the service's detector and the settings debug detector could both hold the microphone, because the service only checked `settingsOpen` on its 1 s tick. | **Fixed.** `RuntimeStatus.settingsOpen` notified a listener (since removed), which the service registers in `onCreate` and clears in `onDestroy`; it posts `syncSoundWithSettings()` to the service handler, so the hand-over happens at once. The service publishes `serviceMicReleased` (true when it holds no detector while settings is open, and when no service runs). The settings debug opens the microphone only when that is confirmed (a release gate, since removed), waits up to 2 s showing "A aguardar…", then reports the microphone as unavailable instead of opening it twice. Superseded: the settings-debug hand-off (listener, release flag and gate) was removed by the always-open microphone redesign below; settings no longer opens the microphone. |
| Info | Unused `launchAppPackage` setter. | **Removed.** `launchAppPackage` is read-only; writes go through `setLaunchChoice`, which stores the certificate pin with it. |

### Security delta at `fbdaa67` (M-1) and redesign: microphone always open while sound detection is on

Owner requirement: «O microfone tem de estar sempre aberto, caso contrário a detecção por som nao vai funcionar».

| Id | Finding | Status |
|---|---|---|
| M-1 | The service released the microphone while settings was open and could fail to reacquire it after settings closed: on Android 14+ adding the microphone foreground-service type from `onStop` or a background restart throws `SecurityException`, which was caught, so sound detection silently stayed off. | **Fixed by redesign.** While sound detection is on, the service never releases its microphone. Removed: the PAUSE/RESUME hand-off, `soundPausedBySettings`, `deferStart`, the `settingsOpen` listener, `serviceMicReleased` and the release gate. The settings debug no longer opens an `AudioRecord`; it reads `RuntimeStatus.soundDbfs` and `soundLevelAt` (in memory, never logged or stored) and computes "would wake" from the current slider value. |
| L-6, L-7 | Findings on the hand-off listener and the bounded release wait. | **Fixed by removal** of that code (and the unused `releaseTimedOut`). |
| Restart timing | Settings changes restarted the service from `onStop`, when the app may already be in the background. | **Fixed.** Sound on/off and sensitivity are applied live (`soundSettingsListener` → `SoundReconcile.reconcile`), never restarting the service. The microphone foreground-service type is requested only while `SettingsActivity` is visible (toggle, sensitivity, permission result, `onResume`). Other pending restarts run in `onPause`, while the activity is still visible, so the camera and microphone types are acquired in the foreground; stream and camera changes restart immediately as before. |

Privacy note: with sound detection on, the microphone is open continuously while the service runs (Android shows its microphone indicator). Audio is still never recorded, stored or sent; only the level is computed in memory. Sound detection stays off by default.

### Boot sequence: overlay before starting the service (leftover M-1 after reboot) — historical, replaced by `BootStartActivity` below

Goal: keep the microphone (and camera) detection running after a reboot, using the existing "Mostrar sobre outras apps" overlay.

**What the platform says and does (checked 2026-12-08):**

- The background foreground-service *start* restriction (Android 12+) is exempt when the app holds `SYSTEM_ALERT_WINDOW`; for apps targeting Android 15+ the app must also have a visible `TYPE_APPLICATION_OVERLAY` window (Android 15 behaviour changes; `FGS_SAW_RESTRICTIONS` in `ActiveServices`).
- Android 15+ additionally forbids `BOOT_COMPLETED` receivers from starting `camera` and `microphone` foreground services (`FGS_BOOT_COMPLETED_RESTRICTIONS`). In AOSP this check only fires when the recorded start reason is `REASON_BOOT_COMPLETED`; a start allowed through the SAW/overlay reason is not that reason, so the overlay *may* avoid this check.
- The separate **while-in-use** restriction (Android 14+) decides whether a camera/microphone-type foreground service may be created from the background. Its exemptions (docs and `ActiveServices.shouldAllowFgsWhileInUsePermissionLocked`, `ForegroundServiceTypePolicy`) are: top/visible process or activity, background-activity-start privilege, system UIDs, temporary allow-list, instrumentation/START_ACTIVITIES_FROM_BACKGROUND, allow-listed packages, device owner. **`SYSTEM_ALERT_WINDOW` and overlay windows are not in that list.** If the check fails, `startForeground` with the camera or microphone type throws `SecurityException`.

So the premise that SAW plus a visible overlay exempts the while-in-use camera/microphone types is **not supported** by the documentation or the AOSP source. The overlay should still help with the generic background-start and BOOT_COMPLETED-type restrictions, but on Android 14+ the while-in-use check is expected to refuse the camera type after a reboot unless something makes the app "visible". This is **unverified on a device**; only a reboot test on Android 14–16 can settle it.

**Implemented sequence** (`BootReceiver` → `BootSequenceRunner`, pure plan `BootSequence.plan`):

1. `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED` (auto-start and detection on, existing idle-permission gate unchanged).
2. If SAW is granted: add one `BootOverlay` window first, wait until it reports `windowVisibility == VISIBLE` (poll 50 ms, at most 1 s), then `startForegroundService(MotionService)`. The service asks for `camera|microphone` when sound detection is on and `RECORD_AUDIO` is granted, and falls back to `camera` if Android refuses the microphone type (unchanged).
3. The receiver waits until the service reports `startForeground` succeeded or failed (`RuntimeStatus.foregroundStart`), or 3 s. On failure or timeout the "retomar deteção" notification is posted.
4. Then, after a real boot only, the chosen app is launched with the **same** overlay (the launcher takes ownership and removes it). Otherwise the runner removes the overlay. Always removed; total worst case about 1 + 3 + 4 + 1 s, inside the ~10 s `goAsync` budget.
5. If SAW is not granted, or the overlay cannot be added on Android 15+: previous behaviour (direct start attempt on API 26–34, notification on 35+).

**Overlay window properties:** `TYPE_APPLICATION_OVERLAY`, 24x24 dp, black at alpha 24/255 (about 9 %), top-start corner, `FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE`, hidden from accessibility, title "Motion Wake — arranque". Changed from 1x1 px / alpha 1/255 to make it less likely that the surface is treated as invisible. AOSP tracks overlay UI (`Session.onWindowSurfaceVisibilityChanged` → `hasOverlayUi`) by surface visibility, not alpha, so a near-transparent window should count; **not verified on a device**. Alpha is far below the 0.8 maximum obscuring opacity for touches, and the window is not touchable, so it cannot intercept or obscure touches. It is shown for at most ~9 s after boot.

No new permissions, components or exported surfaces. The overlay never reads input.

### Boot sequence: invisible `BootStartActivity` (replaces the overlay-before-service sequence above)

The overlay-before-service sequence in the previous section is **removed** (`BootOverlay`, `BootSequenceRunner` and `AppLauncher.launchFromBackground` deleted). It could not satisfy the while-in-use rule for camera/microphone foreground services.

**Route used:** start the foreground service while one of our own activities is resumed (app in the foreground / top state). The receiver can start that activity from the background because it holds `SYSTEM_ALERT_WINDOW`.

**Evidence (checked 2026-12-08):**

- (a) BAL via SAW, API 29–37. Android docs ("Restrictions on starting activities from the background", "Activity security"): among the conditions that allow starting an activity from the background is "The app is granted the `SYSTEM_ALERT_WINDOW` permission by the user". AOSP `BackgroundActivityStartController` (branches `android15-release`, `android16-release` and `main`): `mCheckCallerHasSawPermission` allows the caller when `hasSystemAlertWindowPermission(...)`, with **no visible-overlay requirement**; it is in the caller chain for direct `startActivity` calls. The Android 15 note "Block non-visible windows from being considered for background activity launches" concerns windows counted as *visible windows*, not the SAW permission exemption. The Android 15 "visible overlay" requirement applies to background *foreground-service* starts (`FGS_SAW_RESTRICTIONS`), which this route no longer uses. So no overlay is needed for the BAL start, and `BootOverlay` was removed.
- (b) While-in-use for an FGS started from a top activity that then finishes. Docs: "if your foreground service needs a while-in-use permission, you must call `Context.startForegroundService()` … while your app has a visible activity". AOSP `ActiveServices.shouldAllowFgsWhileInUsePermissionLocked` allows it when the caller uid state is `<= PROCESS_STATE_TOP` or `isUidForeground(callingUid)`. The result is stored on the `ServiceRecord` (`mAllowWiu_noBinding`) and is only recomputed while it is `REASON_DENIED`; it is reset when the service leaves the foreground (`resetFgsRestrictionLocked`). `OomAdjuster` grants `PROCESS_CAPABILITY_FOREGROUND_CAMERA/MICROPHONE` from that stored value while the service is foreground. So finishing the activity afterwards should not remove the camera/microphone capability. **Not verified on a device.**

**New surface and why it is safe:**

| Item | Design |
|---|---|
| `BootStartActivity` | `exported="false"`, no intent-filter, `excludeFromRecents`, `noHistory`, own `taskAffinity` (`app.wakeupjh.bootstart`), `singleInstance`, `Theme.Translucent.NoTitleBar`, no content view. Reads no extras, data or action. |
| One-shot token | `BootStartToken` (in memory only). `BootReceiver` issues it right before `startActivity`; the activity consumes it once in `onResume`. Without a token (recents, task restore, any other start) it finishes immediately. If `startActivity` throws, the token is revoked and the old behaviour follows. |
| Keyguard | No `showWhenLocked`, `turnScreenOn`, `requestDismissKeyguard` or related flags. `BOOT_COMPLETED` is delivered after the user unlocks. |
| Service start | Only in `onResume`, after the token is consumed. Waits for `RuntimeStatus.foregroundStart` up to 3 s (main looper, polling 50 ms, deadline not reset on pause/resume). |
| Chosen app | Launched from the visible activity via `AppLauncher.launch` (same validation and certificate pin as before), only on a real boot with a valid pinned choice. |
| Failure | Service start refused or timed out: "retomar deteção" notification; the chosen app is still launched if planned. |

Not verified on a device: the activity start from the boot receiver on Android 10–17, the while-in-use grant, and that the translucent activity is not noticeable.

### Review fixes after `a740198` (security PASS with functional Mediums; code review REQUEST CHANGES)

| Id | Finding | Status |
|---|---|---|
| M-3 / code M1 | A background `startActivity` that Android silently drops returns normally, so `BootReceiver` assumed `BootStartActivity` would run and did no fallback. | **Fixed.** `BootReceiver` uses `goAsync` and checks after 4.5 s. Pure `BootFallback.decide(tokenConsumed, serviceRunning, sdkInt)`: if the token was consumed or the service runs, nothing; otherwise the token is revoked and on API 26–34 a direct `startForegroundService` is tried, on 35+ (or if that fails) the "retomar deteção" notification is posted. Then the `PendingResult` is finished. Unit tests in `BootFallbackTest`. |
| L-8 | Boot token had no expiry. | **Fixed.** `BootStartToken.Grant` carries `issuedAt`; `consume` refuses grants older than 30 s. Unit test. |
| M-2 / code L1 | If the sound capture thread died, nothing restarted it and `soundActive` stayed true. | **Fixed.** The 1 s tick runs a watchdog: when sound is on, the microphone type is held and the detector is not running, it reconciles with a back-off (5 s, doubling to 60 s, reset on success; pure `SoundWatchdog`, unit tested) and sets `soundActive=false` when the thread died (no `join` on the main thread). The notification and the settings debug show «Som: indisponível» when sound is on and not active; when the microphone type is not held the notification shows «Microfone bloqueado pelo Android — abra a app». |
| Code L1b | Settings restarted the service from `onPause` for camera sensitivity and idle mode/seconds, closing the microphone needlessly. | **Fixed.** Those changes are applied live through `RuntimeStatus.liveSettingsListener` (`ScreenState.update` keeps the current screen state). The immediate restart remains only for stream and camera-lens changes, from the visible screen. No restart from `onPause`. |
| Code L1c | Switching sound on while the service was not running did nothing. | **Fixed.** The sound toggle starts the service from the visible settings screen (so the microphone type is allowed) when detection is enabled. |
| Code L2 | `BootStartActivity` finished right after launching the chosen app; the documented second attempt no longer existed. | **Fixed.** Two attempts, the second 1 s later only if the first reported failure; `finish()` is delayed 500 ms after the last attempt. |
| Code L3 | "Última abertura no arranque" was not refreshed. | **Fixed.** It is refreshed by the periodic settings refresh loop and labelled "Desde o último arranque da app". |
| Code L4 | `BootStartActivity.onResume` could start a second polling chain. | **Fixed.** A `polling` guard. |
| L-9 | `onDestroy` cleared the settings listener even if a newer service instance had registered its own. | **Fixed.** Cleared only if it is this instance's listener (identity check), for both listeners. |
| Nits | Unused `BootPolicy.shouldLaunchApp` and `Plan.microphoneType`; shadowing `micAllowed` local; `soundSensitivity` not volatile; `setLaunchChoice` comment. | **Fixed.** |

### Final review fixes after `19392ed` (security PASS, Lows only; code review REQUEST CHANGES, one Medium)

Unified boot-token design:

| Id | Finding | Resolution |
|---|---|---|
| Code M-new / L-10 | The 4.5 s fallback revoked the boot token, so a `BootStartActivity` that resumed late could not run. | **Fixed.** The fallback never revokes the token (on any path, including NONE). The token stays valid until its 30 s expiry. The fallback still does a direct start (API 26–34) or posts the "retomar deteção" notification (35+) when the token is unconsumed and the service is not running. |
| Late activity | An activity arriving after a fallback, or with the service already running. | **Fixed.** It consumes the token (still one-shot, so at most one app launch per boot sequence). Pure `BootActivityPlan.step(serviceRunning)`: if the service runs, it skips its own service start and poll and goes straight to launching the pinned app. If the service is running, the "retomar deteção" notification is cancelled. |
| Repeated start | A repeated `onStartCommand` left `foregroundStart` PENDING, which could cause a false failure notification. | **Fixed.** The repeated-start branch sets `foregroundStart = STARTED`. Contract test. |
| L-11 | `goAsync` keeps the receiver alive only about 10 s. | **Accepted** as inherent to `goAsync`; the 4.5 s check is inside that budget. |
| L-12 | `BootStartToken.issue` replaced a pending valid token, so overlapping `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED` could split the sequence. | **Fixed.** A pending, unexpired token is reused (same identity, expiry counted from the first issue) and the launch flag is merged (true if any broadcast planned the launch). |
| L-13 | When the service's `startForeground` failed, a direct-start fallback was silent. | **Fixed.** The service posts the "retomar deteção" notification itself. |
| Code L5 | `AppSettings.kt` comment said "commit"; the code uses `apply()`. | **Fixed.** The comment says one `apply()` (asynchronous write). |
| Code L5 (pin) | Signing pin on API 26–27. | **Documented:** on API 26–27 the pin uses `GET_SIGNATURES`, which has no certificate rotation lineage; a signer rotation on those releases makes the stored pin stop matching and the chosen app is not launched until it is picked again. API 28+ uses the signing-certificate history. |
| Code Low | `BootStartActivity` destroyed with a pending launch/retry dropped it. | **Fixed.** `onDestroy` performs the chosen-app launch immediately if this activity consumed a grant that planned it and it has not succeeded yet (once; skipped on configuration changes). Starting from `onDestroy` may be refused by Android if the activity is no longer visible; then the status shows FAILED. |

Watchdog comment: it retries on the next 1 s tick when the failure is first noticed, then waits 5/10/20/40/60 s.
