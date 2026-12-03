# Home Assistant / go2rtc

Motion Wake v0.1.7 can serve the tablet camera as an RTSP H.264 stream (off by default).

1. In the app, open **Stream para o Home Assistant**, set **Utilizador** and **Palavra-passe** (12–64 characters: letters, digits, `. _ ~ -`; weak or repetitive passwords are refused). **Gerar** creates a random 20-character password and shows it once so you can copy it into go2rtc, then turn on **Ativar stream RTSP**. On Android 17, allow **Rede local** when asked.
2. Add the stream to go2rtc (or the go2rtc bundled with Home Assistant / Frigate):

```yaml
streams:
  tablet: rtsp://user:pass@TABLET_IP:8554/motionwake
```

Replace `user`, `pass` and `TABLET_IP` with your own values. Keep the real values in your private configuration (for example Home Assistant secrets), never in a public repository.

Details:
- H.264 only (no audio), 1280×720 at 15 fps or the closest size the camera offers, key frame every 2 s.
- RTSP over TCP only (go2rtc's default); UDP transport is refused.
- Digest authentication; only clients with private/LAN addresses are accepted (RFC 1918, link-local, IPv6 ULA) and only on the tablet's Wi-Fi/hotspot/Ethernet interface. Mobile data, VPN and Wi-Fi Direct connections are refused. Loopback (other apps on the tablet) is refused too.
- The video is not encrypted. Use it only on a trusted network and never forward port 8554 to the Internet.
- The image is in the camera sensor orientation. If it appears rotated, rotate it in go2rtc with FFmpeg, for example `tablet_rotated: ffmpeg:tablet#video=h264#rotate=90`.
- While the Motion Wake settings screen is open, the stream pauses (settings uses the camera for its calibration preview): go2rtc gets `503 Service Unavailable` on `DESCRIBE` and reconnects by itself a few seconds after you leave settings.
- Protection against guessing: a viewer that has not authenticated within 10 s is disconnected, at most 2 unauthenticated connections are held at once, and only 1 of those may come from the same address. A reconnect from the same host is accepted as soon as the previous connection is dropped (the server frees the slot before it closes the socket). The limit stays at 1 per address so a single LAN host cannot occupy the whole pre-auth pool. Repeated wrong passwords lock the sender out for 30 s, doubling up to 15 min (a global brake applies to many addresses together; a viewer that is already playing stays trusted and the lock-out level halves after 15 min without failures). Authenticated viewers keep their own 4 slots. A playing viewer that stops reading is disconnected after 10 s.
