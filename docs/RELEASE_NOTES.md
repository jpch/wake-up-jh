# Motion Wake v0.1.5

- Permission buttons are grouped at the top of settings, close together: overlay, app settings, battery, camera and notifications, and modify system settings.
- New idle option, default still **Black screen**:
  - **Black screen**: current opaque overlay with minimum window brightness; display stays on.
  - **Screen off**: actually turns the display off. For tablets with screen lock set to None. Shortens the system screen-off timeout to 1 second while idle, restores it on wake, and does not use device admin. Requires Modify system settings. Refuses to enable if a secure lock is set. Does not bypass PIN/power-button locks.
- versionCode 6. Same application id and signing certificate as v0.1.4, so Obtainium/side-load can update in place once this tag is published.

**Limits:** not physically tested. Some tablets may ignore a 1 second timeout or pause the camera while the panel is off. Black-screen overlay still cannot cover system bars.
