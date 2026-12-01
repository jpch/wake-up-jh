# Plan v0.1.5 — grouped permission buttons and real screen-off option

## Scope
1. Group the Android permission buttons at the top of settings, close together, including camera/notifications (previously at the bottom) and a new Modify system settings button.
2. Add an idle-display choice, default unchanged:
   - Black screen (current overlay, display stay-on lock).
   - Screen off: for tablets with lock set to None. No device admin, no accessibility, no `lockNow`. Shorten `SCREEN_OFF_TIMEOUT` to 1 s while idle (requires `WRITE_SETTINGS`), release the display wake lock, keep the CPU lock and camera running, restore the original timeout and re-acquire the display lock with `ACQUIRE_CAUSES_WAKEUP` on motion/MQTT. Persist the original timeout and restore it on start, stop, lock, or permission loss.
3. Do not reintroduce device admin. Do not make the repository public. Do not create a GitHub release (v0.1.4 stays the latest).

## Limits
Some devices ignore a 1 s system timeout or pause the camera while the panel is off. Not physically tested. If the process is killed after the timeout was shortened and WRITE_SETTINGS was revoked, the short timeout may remain until the permission is granted again and the app starts.
