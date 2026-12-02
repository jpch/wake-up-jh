# Plan 0.1.6

1. Remove the MQTT bridge, its input validation, the Paho dependency and network permissions. Purge stored broker settings on first start.
2. Screen off mode: on idle, show the opaque overlay without FLAG_KEEP_SCREEN_ON (when overlay permission exists) before shortening the system timeout, so a fully covered app with a live video stream no longer keeps the display on. Hide it on wake.
3. Contract tests: no network permissions or network APIs; overlay keep-screen-on is conditional.
