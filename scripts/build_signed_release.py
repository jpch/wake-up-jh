#!/usr/bin/env python3
"""Release-only entrypoint. No secret value is logged, placed in argv, or retained in the repo."""
import base64
import binascii
import os
from pathlib import Path
import subprocess
import tempfile

REQUIRED = ("SIGNING_KEYSTORE_B64", "SIGNING_STORE_PASSWORD", "SIGNING_KEY_ALIAS", "SIGNING_KEY_PASSWORD")


def build_signed_release(environment=None, runner=None):
    environment = dict(os.environ if environment is None else environment)
    runner = subprocess.run if runner is None else runner
    for name in REQUIRED:
        if not environment.get(name):
            raise SystemExit("Missing required signing secret: " + name)
    try:
        keystore = base64.b64decode(environment["SIGNING_KEYSTORE_B64"], validate=True)
    except (ValueError, binascii.Error):
        raise SystemExit("Invalid signing keystore encoding; no value logged.") from None
    if not keystore:
        raise SystemExit("Empty signing keystore.")
    with tempfile.TemporaryDirectory(prefix="wake-up-jh-signing-", dir=environment.get("RUNNER_TEMP")) as temporary:
        path = Path(temporary) / "release.p12"
        with path.open("xb") as stream:
            os.chmod(path, 0o600)
            stream.write(keystore)
        child = environment.copy()
        child.pop("SIGNING_KEYSTORE_B64", None)
        child["SIGNING_KEYSTORE_PATH"] = str(path)
        child["SIGNING_REQUIRED"] = "true"
        result = runner(["./gradlew", "--offline", "--no-daemon", "--no-configuration-cache", "--no-build-cache", "--project-cache-dir", str(Path(temporary) / "gradle-project-cache"), "assembleRelease"], env=child)
        if result.returncode:
            raise SystemExit(result.returncode)


if __name__ == "__main__":
    build_signed_release()
