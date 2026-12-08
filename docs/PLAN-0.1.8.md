# Plan 0.1.8 — sound debug, auto-start switch, open another app after boot

versionCode 9, versionName 0.1.8. Repository text in English; app UI strings in PT-PT; README in PT.

## Repository note (read first)

`origin/main` received three direct commits on 2026-12-08 (`adef834`, `4f18e5b`, `08a7b98`) after v0.1.7. They
added `AppSettings.autoStartOnBoot`, `AppSettings.launchAppPackage` and the `BootReceiver` guard, but they also
replaced `MotionService.kt` and `SettingsActivity.kt` with the literal text `CONTENT_FROM_FILE` (about 800 lines
deleted), so `main` does not compile (CI run `48152056532` failed). Their author/committer is a personal address.
This branch starts from `origin/main` and its first commit restores both files byte for byte from the v0.1.7
release commit (`ca58727`). History cannot be rewritten without a force push, which needs the owner's explicit OK.

## Scope

1. **Sound debug in settings**, modelled on the camera calibration preview.
2. **Switch "Arrancar automaticamente com o tablet"** bound to `AppSettings.autoStartOnBoot` (default true).
3. **Open a chosen app after boot** (e.g. Home Assistant) using `AppSettings.launchAppPackage`, with a picker.

## 1. Sound debug

- Redesign (owner requirement: the microphone must always stay open while sound detection is on): the settings debug
  does **not** open the microphone. It reads the service detector's level from `RuntimeStatus` (`soundDbfs` and
  `soundLevelAt`, in memory) and shows `SoundDebug.state`: «Ligue a deteção por som», «Serviço parado», microphone
  unavailable, «sem leitura» (older than 1.5 s) or the live line.
- UI: a meter bar and one line: `Som agora: -37 dBFS · acorda a partir de -28 dBFS · ACORDARIA`. The wake decision is
  computed from the live level and the **current** sensitivity (`SoundDebug.reading`). The sensitivity dialog shows the
  same live line while the slider moves, so the effect is visible before pressing OK.
- The service never releases the microphone because settings opened. Sound on/off and sensitivity are applied live
  (`RuntimeStatus.soundSettingsListener`, pure rule `SoundReconcile.reconcile`); the service is not restarted.
- The microphone foreground-service type is requested only while `SettingsActivity` is visible (toggle, sensitivity OK,
  permission result, `onResume`), never from `onStop` or a background restart, because Android 14+ refuses it then.
- Other pending restarts (camera sensitivity, idle mode/seconds) run in `onPause`, while the activity is still visible,
  so the camera and microphone types are acquired in the foreground. Stream and camera choice restart immediately.
- Permission: nothing new in the manifest. The existing "Microfone" row and the sound switch request `RECORD_AUDIO`;
  if denied the debug line says so and detection stays as before (service reports the microphone as unavailable).
  Sound detection stays off by default, so the microphone is never opened on a default install.
- The level lives in two volatile fields. It is never logged, stored or sent. Stale readings (>1.5 s) show "A medir…".

## 2. Auto-start switch

- New switch in a new section "Arranque", bound to `autoStartOnBoot`.
- `BootReceiver` already returned early when off; the decision now lives in `BootPolicy.shouldResumeDetection` so it
  is unit tested. Existing gates (legacy cleanup, `enabled`, overlay / write-settings) are unchanged.

## 3. Open another app

### UI
- Row "Abrir outra app depois do arranque": picker (MAIN/LAUNCHER apps, label + package, "Nenhuma").
- Row "Abrir agora (teste)": starts the chosen app from the visible settings screen (always allowed).
- Row "Permissão para abrir a app": status of "Mostrar sobre outras apps" with a button to the system screen.
- The stored package is re-validated (still has a launcher activity, is not our own package) on every settings
  resume and again at launch time. A stale value is shown as "Indisponível" and is never launched.

### Package visibility
`<queries><intent> MAIN + LAUNCHER </intent></queries>`. No `QUERY_ALL_PACKAGES`. The picker only sees apps that
have a launcher icon; the list is not stored or logged, only the chosen package name (in the encrypted settings).

### Background activity launch (BAL) — what was researched and chosen

A `BOOT_COMPLETED` receiver (and a foreground service) has no visible window, so since Android 10 (API 29)
`startActivity` is blocked unless an exemption applies. Android's activity security page lists the exemptions:
visible window, IME, PendingIntent sent by the system, `SYSTEM_ALERT_WINDOW` granted by the user,
`START_ACTIVITIES_FROM_BACKGROUND` (signature permission, not available), bound by a privileged service, launcher,
core OS. Android 14 (sender opt-in), 15 (creator opt-in, task-stack hardening) and 17 (`IntentSender` opt-in)
tightened **PendingIntent** launches; they do not affect a direct `startActivity` from our own process.
Android 15 also narrowed the `SYSTEM_ALERT_WINDOW` exemption for starting **foreground services** to apps with a
visible overlay window.

Options compared:

| Option | Verdict |
|---|---|
| Direct `startActivity` from `BootReceiver` / service | Blocked on API 29+. Kept only as the fallback when overlay permission is missing (fails silently). |
| Transparent trampoline activity started from the receiver | The trampoline start is itself a BAL; no gain. Also adds an exported-looking activity (the contract test allows one). Rejected. |
| Full-screen-intent notification | Android 14+ restricts `USE_FULL_SCREEN_INTENT` to calling/alarm apps unless the user grants a special access; shows only on a locked screen otherwise; a plain notification needs a tap. Rejected. |
| PendingIntent sent by us with `MODE_BACKGROUND_ACTIVITY_START_ALLOWED` | Creator opt-in on 15+, extra moving parts; still ultimately relies on our BAL privilege. Rejected. |
| `SYSTEM_ALERT_WINDOW` exemption + a short-lived overlay window | Superseded: the overlay was removed. **Chosen now: the invisible `BootStartActivity`** started by `BootReceiver` through the `SYSTEM_ALERT_WINDOW` background-activity-launch exemption (permission only in AOSP); while it is resumed the service starts in the foreground, so the camera/microphone types are allowed. Earlier text of this row: The app already declares `SYSTEM_ALERT_WINDOW` and already requires the user to grant "Mostrar sobre outras apps" for the black screen, so there is **no new permission and no new manifest entry**. To stay valid if a platform release requires a *visible* overlay (as Android 15 does for foreground services), `AppLauncher` adds a 1x1, not-touchable, not-focusable `TYPE_APPLICATION_OVERLAY` window, waits 300 ms, starts the activity and removes the window after 3 s (the receiver stays alive with `goAsync`). |

Behaviour by API: 26–28 no BAL restriction, direct start; 29–37 overlay + start when the permission is granted,
otherwise a plain start that Android may silently drop; the settings row says "Por autorizar" in that case.
If the launch is blocked or the target disappeared, nothing happens and one non-sensitive line is logged (no package
name). Nothing throws out of the receiver.

### When it launches
Only on `ACTION_BOOT_COMPLETED`, when `autoStartOnBoot` and `enabled` are on and a valid package is chosen. It
runs after the service start attempt (API < 35) or after the "retomar" notification is posted (API 35+, where the
camera service cannot start from boot). It does **not** run on `MY_PACKAGE_REPLACED` (an update must not pull
another app to the front) and **not** when motion wakes the screen: the app that was open before the idle overlay
is still underneath, so waking needs no launch, and launching on every wake would steal focus from whatever the
user opened. Boot only.

## Files

- new `SoundDebug.kt` (reading, plan, format, meter), `AppLauncher.kt` (`LaunchTarget`, `BootPolicy`, `AppLauncher`)
- `SettingsActivity.kt` (debug UI, Arranque section, picker), `MotionService.kt` (live sound reconcile, level for the debug)
- `BootReceiver.kt` (policy + launch), `AppSettings.kt` (package validation), `AndroidManifest.xml` (`<queries>`)
- tests: `SoundDebugTest`, `LaunchTargetTest`, `BootPolicyTest`, `ForegroundTaskContractTest` (launch allow-list)
- docs: README, RELEASE_NOTES, SECURITY_REVIEW, this plan

## Threat model (new surfaces)

| Surface | Risk | Mitigation |
|---|---|---|
| `<queries>` MAIN/LAUNCHER | Learns which launcher apps are installed | Intent-scoped, no `QUERY_ALL_PACKAGES`; list only shown in the picker, never stored, logged or sent |
| Launching another app | Another app or an extra could steer which component starts | Only `launchAppPackage` from our encrypted settings; target component resolved from the system's MAIN/LAUNCHER query for exactly that package; own package refused; no extras, data or intent read from any inbound intent; no new exported component; `BootReceiver` stays `exported=false` |
| Package swap (uninstalled, replaced by another app with the same name) | Wrong app launched | Signing-certificate SHA-256 pinned at pick time and checked before every launch (security review L-1) |
| Overlay window | Tapjacking / covering UI | 1x1, `FLAG_NOT_TOUCHABLE`, `FLAG_NOT_FOCUSABLE`, ~3 s, no content, only added when the user already granted the permission |
| Sound debug | Microphone use while settings is open; level leakage | Only when the user switched sound detection on and granted the microphone; own `AudioRecord` path (no `MicrophoneManager`); level in memory only, never logged; `FLAG_SECURE` window |
| Hard bans | Device admin, `lockNow`, accessibility, keyguard dismiss, PIN bypass | Unchanged and still asserted by `ForegroundTaskContractTest` |

## Tests

- `SoundDebugTest`: sensitivity to wake decision at the boundary and live re-evaluation, stale handling, plan states, format, meter range.
- `LaunchTargetTest`: rejects null, blank, whitespace, malformed, own package, non-launchable; accepts launchable; trims.
- `BootPolicyTest`: boot + toggle + package, update broadcast, toggle off, detection not enabled, no package.
- `ForegroundTaskContractTest`: `startActivity` only in `ManualPermissions` and `AppLauncher`; `AppLauncher` has one `startActivity`, no extras, own-package guard; manifest has the launcher `<queries>`, no `QUERY_ALL_PACKAGES`, one activity; `AudioRecord` still only in `SoundDetector`.
- Python: `scripts/tests` and `verify_release_apk.py --dexdump` on the release APK (no `MicrophoneManager`).

## Acceptance criteria

1. Settings shows live dBFS and "ACORDARIA" with sound on and microphone granted; moving the slider changes the decision live.
2. Closing settings releases the debug microphone; the service resumes its own detector.
3. The Arranque switch persists and `BootPolicy` honours it.
4. With HA chosen and overlay permission granted, a reboot (autoStart + detection enabled) brings HA to the front on API 29–37 (device verification pending).
5. No new permission; manifest diff is the `<queries>` entry only; `./gradlew test lint assembleRelease`, python tests and the dex check pass.
