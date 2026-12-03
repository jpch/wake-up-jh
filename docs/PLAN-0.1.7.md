# Plan 0.1.7 — settings redesign, camera choice, sound detection, RTSP stream

versionCode 8, versionName 0.1.7. Repository text in English; app UI strings in PT-PT; README in PT.

## Scope

1. **Settings redesign** (Fully Kiosk "Motion Detection" style). A plain preferences list: each row shows a title, a grey line with the current value, and opens a dialog (choice, slider or text) on tap. Sections: Permissões, Deteção por câmara, Deteção por som, Ecrã, Stream para o Home Assistant. `FLAG_SECURE` and `filterTouchesWhenObscured` stay. Idle seconds and the black/off idle modes stay (black is the default).
2. **One sensitivity (0–100, higher = more sensitive)** replaces the two wake/keep percentage fields. `Sensitivity.wakeThreshold(s) = 0.5 × 0.02^(s/100)` (s=0 → 50 % of cells, s=100 → 1 %); keep threshold = wake / 4 (the old default ratio 12/3). Existing `wake`/`keep` values are migrated once to the nearest sensitivity (`Sensitivity.fromWakePercent`), then removed. The default (36) maps to the old 12 % / 3 % behaviour.
3. **Camera choice** front/back via CameraX. Only cameras reported by `ProcessCameraProvider.hasCamera` are offered. Default front; an unavailable saved choice falls back to the one that exists.
4. **Calibration preview only inside settings**: a small `PreviewView` and a live motion % from an `ImageAnalysis` bound to the settings Activity lifecycle. While settings is open the service ignores analysis results and keeps the screen visible (CameraX suspends the service's camera binding while the Activity owns the camera). Never an overlay over other apps.
5. **Sound detection**: off by default, sensitivity 0–100. `AudioRecord` (16 kHz mono PCM16) is read into a reused in-memory buffer; only the RMS level (dBFS) is computed and kept. Threshold `-10 − 0.5 × s` dBFS. A loud sound counts as motion (wakes and renews). Requires `RECORD_AUDIO` and the `microphone` foreground service type. Android 14+ while-in-use rules: the microphone type can only start while the app is visible; after a reboot the microphone works once the app is opened. If Android refuses the microphone type, the service continues with the camera only and says so.
6. **RTSP H.264 stream** (off by default) for Home Assistant / go2rtc: `rtsp://user:pass@TABLET_IP:8554/motionwake`, 1280×720 @ 15 fps (or the closest size CameraX offers), hardware H.264 via RootEncoder's `VideoEncoder` (MediaCodec, surface input) fed by a CameraX `Preview` use case on the **same** camera binding as motion analysis. Runs regardless of screen state. The foreground notification shows when the stream is on; settings shows the URL with the password masked.

## Deviation: RTSP control plane

The RootEncoder RTSP server plugin (`pedroSG94/RTSP-Server` 1.4.3) was reviewed and **not** used:
- authentication is only checked on `DESCRIBE`; a client can send `SETUP`/`PLAY` directly and receive video without credentials (auth bypass);
- Basic auth only, compared with `==`;
- no hook to reject a client by address before it is served, the path is not enforced, and response/request logging is on by default.

Instead the app uses RootEncoder **`encoder` 2.8.1** (Apache-2.0) for hardware H.264 encoding and a small, auditable RTSP server in `RtspServer.kt`:
- accepts TCP on 8554; the peer address is checked first (`LanAddress`): RFC 1918, IPv4/IPv6 link-local, IPv6 ULA (and IPv4-mapped forms), and only when the accepted socket's local address belongs to a Wi-Fi/hotspot/Ethernet interface (loopback only in tests); any other peer is closed before a byte is read;
- RTSP Digest authentication (MD5, RFC 2617 without qop, as used by go2rtc/ffmpeg) on **every** method except `OPTIONS`; constant-time comparison; random nonce per connection; connection closed after 3 failures; no Basic (no cleartext password on the wire);
- path must be `/motionwake` (optionally followed by `/trackID=0`), otherwise 404;
- only RTP over the RTSP TCP connection (interleaved); UDP transport gets 461, so the app never sends datagrams to client-chosen ports;
- bounded request size (8 KiB), an absolute 10 s deadline from accept to authenticated `PLAY`, at most 2 unauthenticated connections (1 per peer) and 4 authenticated ones, at most 2 pre-auth `OPTIONS`, `$` frames refused before `PLAY`, per-peer and global failure back-off, bounded per-client queue (drops until the next key frame when a client is slow);
- H.264 RTP packetisation (RFC 6184 single NAL / FU-A) in `H264Rtp.kt`, unit tested;
- credentials never logged; the server does not log at all.

## Files

- `AppSettings.kt`: new keys (sensitivity, camera, sound, stream user/password), legacy migration.
- `Sensitivity.kt`, `AudioLevel.kt`, `LanAddress.kt`, `RtspAuth.kt`, `H264Rtp.kt`: pure logic, unit tested.
- `SettingsActivity.kt`: rewritten list UI, preview, permission flow.
- `MotionService.kt`: camera selection, preview/stream use case, sound detector, notification text, pause while settings open.
- `SoundDetector.kt`: microphone level only.
- `StreamEncoder.kt`: RootEncoder `VideoEncoder` wrapper.
- `RtspServer.kt`: the only file allowed to use sockets.
- Manifest: `INTERNET` (server only), `ACCESS_LOCAL_NETWORK` (Android 17 requires it to accept LAN connections for apps targeting API 37), `RECORD_AUDIO`, `FOREGROUND_SERVICE_MICROPHONE`; service type `camera|microphone`.
- Gradle: JitPack restricted to group `com.github.pedroSG94.RootEncoder` with `exclusiveContent`; exact version; SHA-256 of both AARs checked before build; Ktor (only used by RootEncoder's unused client sockets) excluded.

## Threat model

Assets: camera images, microphone, RTSP credentials, screen state. New boundaries: LAN → RTSP server; microphone → process.
- Remote viewer on the LAN without credentials → Digest auth on every method, rate limited per connection.
- Internet / VPN / CGNAT peer reaching the port (port forward, routed network) → closed by the address allow-list before reading.
- Credential theft: stored in EncryptedSharedPreferences (Keystore), backup and device transfer disabled, password masked in UI, `FLAG_SECURE`, never logged, never in the URL shown. Digest keeps the password off the wire; the RTSP video itself is not encrypted (RTSP has no TLS here) — documented: trusted LAN only.
- Resource exhaustion → client cap, bounded buffers, timeouts.
- Audio exfiltration → no audio encoder, no file output, no network path; only a number (dBFS) in memory. Contract test enforces it.
- Silent surveillance → stream off by default, refuses to start without user and password, notification text says the stream is on, Android camera/mic indicators remain.
- Unchanged hard rules: no device admin, `lockNow`, accessibility, keyguard dismiss or PIN bypass; no outbound connections, MQTT, okhttp, `HttpURLConnection` or telemetry.

## Tests

JVM unit tests: sensitivity mapping and monotonicity, settings migration, LAN allow-list (IPv4/IPv6/mapped), Digest auth (valid, wrong password, wrong user, missing, replayed nonce from another connection), RTSP request parsing and path check, H.264 RTP packetisation, audio RMS/threshold. Contract tests updated deliberately: sockets only in `RtspServer.kt` and only server-side (`ServerSocket`, `accept`), no `connect(`/`DatagramSocket`/URL APIs anywhere; audio code has no file or recorder output; existing lock/overlay contracts unchanged. `testDebugUnitTest lintDebug assembleDebug` and the Python release tests must pass. Physical tablet testing is still required.
