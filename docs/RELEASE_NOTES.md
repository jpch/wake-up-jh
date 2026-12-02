# Motion Wake v0.1.6

- **MQTT removed.** No broker connection, no Home Assistant discovery and no data sent anywhere. The app no longer requests Internet or local network permissions. Stored broker host, user, password, device name and id are deleted on first start after updating.
- **Screen off works over apps that keep the screen on.** In Screen off mode, when Display over other apps is allowed, the app also covers the foreground app with an opaque black window that does not keep the screen on. A covered app, such as a Home Assistant dashboard with a live camera stream, should then stop holding the display on. Black screen mode is unchanged.
- **Fade in and out.** The black screen fades in over 1.5 s while brightness ramps down, and fades out over 0.5 s on wake. In Screen off mode the display turns off only after the fade, and wakes to black before fading back to the app.
- versionCode 7. Same application id and signing certificate, installs over v0.1.5.

**Limits:** not physically tested. Whether a covered app stops holding the screen on depends on the Android version and device. A secure lock is still never bypassed; a Swipe lock still shows after the display turns off, so use lock screen None.
