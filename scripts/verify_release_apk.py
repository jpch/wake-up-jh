#!/usr/bin/env python3
"""Verify the public release identity and non-debuggable package before publishing an APK."""
import argparse
from pathlib import Path
import re
import subprocess


def verify_metadata(signature_output, badging_output, expected_fingerprint, tag):
    expected = expected_fingerprint.strip().lower()
    if not re.fullmatch(r"[0-9a-f]{64}", expected):
        raise ValueError("Invalid expected public signing fingerprint.")
    # Build Tools 37 uses "V2 Signer:"; older versions use "Signer #1".
    # Multiple scheme reports may repeat the same certificate, but never allow two APK signers.
    counts = re.findall(r"^Number of signers: ([0-9]+)$", signature_output, re.MULTILINE)
    signers = re.findall(r"^(?:Signer #\d+|V\d+(?:\.\d+)? Signer):? certificate SHA-256 digest: ([0-9a-fA-F]{64})$", signature_output, re.MULTILINE)
    legacy_indices = re.findall(r"^Signer #(\d+) certificate SHA-256 digest:", signature_output, re.MULTILINE)
    if counts != ["1"] or not signers or set(legacy_indices) - {"1"} or any(signer.lower() != expected for signer in signers):
        raise ValueError("Release signing certificate does not match the fixed public fingerprint.")
    if "application-debuggable" in badging_output:
        raise ValueError("Refusing to publish a debuggable APK.")
    if not re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+", tag):
        raise ValueError("Invalid release tag.")
    version = re.search(r"versionName='([^']+)'", badging_output)
    package = re.search(r"package: name='([^']+)'", badging_output)
    if not version or version[1] != tag[1:] or not package or package[1] != "app.wakeupjh":
        raise ValueError("APK package/version does not match the release tag.")
    return expected


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("apk"); parser.add_argument("tag")
    parser.add_argument("--apksigner", required=True); parser.add_argument("--aapt", required=True)
    parser.add_argument("--fingerprint", default="signing/release-cert-sha256.txt")
    args = parser.parse_args()
    signature = subprocess.check_output([args.apksigner, "verify", "--verbose", "--print-certs", args.apk], text=True)
    badging = subprocess.check_output([args.aapt, "dump", "badging", args.apk], text=True)
    fingerprint = verify_metadata(signature, badging, Path(args.fingerprint).read_text(), args.tag)
    print("Release APK verified: fixed SHA-256 certificate " + fingerprint + "; non-debuggable; package/version match.")


if __name__ == "__main__":
    main()
