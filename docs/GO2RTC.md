# Home Assistant / go2rtc

Motion Wake v0.1.7 can serve the tablet camera as an RTSP H.264 stream (off by default).

1. In the app, open **Stream para o Home Assistant**, set **Utilizador** and **Palavra-passe** (8–64 characters: letters, digits, `. _ ~ -`), then turn on **Ativar stream RTSP**. On Android 17, allow **Rede local** when asked.
2. Add the stream to go2rtc (or the go2rtc bundled with Home Assistant / Frigate):

```yaml
streams:
  tablet: rtsp://user:pass@TABLET_IP:8554/motionwake
```

Replace `user`, `pass` and `TABLET_IP` with your own values. Keep the real values in your private configuration (for example Home Assistant secrets), never in a public repository.

Details:
- H.264 only (no audio), 1280×720 at 15 fps or the closest size the camera offers, key frame every 2 s.
- RTSP over TCP only (go2rtc's default); UDP transport is refused.
- Digest authentication; only clients with private/LAN addresses are accepted (RFC 1918, loopback, link-local, IPv6 ULA).
- The video is not encrypted. Use it only on a trusted network and never forward port 8554 to the Internet.
- The image is in the camera sensor orientation. If it appears rotated, rotate it in go2rtc with FFmpeg, for example `tablet_rotated: ffmpeg:tablet#video=h264#rotate=90`.
- While the Motion Wake settings screen is open, the stream image pauses (settings uses the camera for its calibration preview).
