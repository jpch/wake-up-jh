# Motion Wake v0.1.7

- **New settings screen.** A simple list in the style of Fully Kiosk's Motion Detection settings: each row shows its current value and opens a dialog. Sections: Permissões, Deteção por câmara, Deteção por som, Ecrã, Stream para o Home Assistant. Changes apply immediately.
- **One sensitivity (0–100).** Replaces the two wake/keep percentages; higher is more sensitive. Saved values are migrated automatically (the old 12 % / 3 % defaults become 36).
- **Front or back camera.** Only cameras the tablet has are offered. Front stays the default.
- **Calibration preview** inside settings only: a small preview and the live motion percentage. Background detection pauses while settings is open. Never shown over other apps.
- **Sound detection** (off by default): a loud sound counts as motion. Only the sound level is computed in memory; audio is never recorded, stored or sent. Needs the microphone permission; after a reboot the microphone works once the app has been opened (Android 14+ rule).
- **RTSP stream for Home Assistant / go2rtc** (off by default): `rtsp://user:pass@TABLET_IP:8554/motionwake`, H.264 1280×720 at 15 fps, hardware encoded, Digest authentication, LAN clients only, runs whether the screen is on or off. The notification says when the stream is on. See [GO2RTC.md](GO2RTC.md).
- Internet permission returns **only** for the RTSP server, which accepts connections and never connects out. Android 17 also requires the local network permission to accept LAN viewers.
- versionCode 8. Same application id and signing certificate, installs over v0.1.6.

**Limits:** not tested on a physical tablet. The stream image is not rotated; the stream pauses while settings is open; some devices may stop the camera or Wi-Fi when the display is off.
