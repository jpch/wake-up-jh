import base64
import importlib.util
import os
from pathlib import Path
import re
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]

def load(name):
    spec = importlib.util.spec_from_file_location(name, ROOT / "scripts" / (name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module

builder = load("build_signed_release")
verifier = load("verify_release_apk")


class SigningBoundaryTests(unittest.TestCase):
    def environment(self, directory):
        # Synthetic fixtures only: these are not signing credentials or a keystore.
        return dict(RUNNER_TEMP=directory, SIGNING_KEYSTORE_B64=base64.b64encode(b"synthetic test fixture").decode(), SIGNING_STORE_PASSWORD="fixture-store-value", SIGNING_KEY_ALIAS="fixture-alias", SIGNING_KEY_PASSWORD="fixture-key-value")

    def test_private_temporary_file_minimal_child_environment_and_cleanup(self):
        observed = []
        with tempfile.TemporaryDirectory() as directory:
            environment = self.environment(directory)
            def runner(command, env):
                path = Path(env["SIGNING_KEYSTORE_PATH"])
                observed.append(path)
                self.assertEqual(path.read_bytes(), b"synthetic test fixture")
                self.assertEqual(path.stat().st_mode & 0o777, 0o600)
                self.assertEqual(path.parent.stat().st_mode & 0o777, 0o700)
                self.assertNotIn("SIGNING_KEYSTORE_B64", env)
                self.assertEqual(env["SIGNING_REQUIRED"], "true")
                cache = Path(command[command.index("--project-cache-dir") + 1])
                self.assertEqual(cache.parent, path.parent)
                for argument in ("--offline", "--no-daemon", "--no-configuration-cache", "--no-build-cache", "assembleRelease"):
                    self.assertIn(argument, command)
                for name in builder.REQUIRED:
                    self.assertNotIn(environment[name], command)
                return subprocess.CompletedProcess(command, 0)
            builder.build_signed_release(environment, runner)
            self.assertFalse(observed[0].exists())
            self.assertEqual(list(Path(directory).iterdir()), [])

    def test_cleanup_on_gradle_failure(self):
        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaises(SystemExit) as failure:
                builder.build_signed_release(self.environment(directory), lambda *args, **kwargs: subprocess.CompletedProcess(args[0], 17))
            self.assertEqual(failure.exception.code, 17)
            self.assertEqual(list(Path(directory).iterdir()), [])

    def test_cleanup_on_process_exception(self):
        with tempfile.TemporaryDirectory() as directory:
            def failure(*args, **kwargs):
                raise OSError("synthetic process failure")
            with self.assertRaises(OSError):
                builder.build_signed_release(self.environment(directory), failure)
            self.assertEqual(list(Path(directory).iterdir()), [])

    def test_every_missing_secret_fails_before_process_launch(self):
        for name in builder.REQUIRED:
            with self.subTest(name=name), tempfile.TemporaryDirectory() as directory:
                environment = self.environment(directory)
                environment.pop(name)
                with self.assertRaises(SystemExit) as failure:
                    builder.build_signed_release(environment, lambda *args, **kwargs: self.fail("No process may run"))
                self.assertEqual(str(failure.exception), "Missing required signing secret: " + name)
                self.assertEqual(list(Path(directory).iterdir()), [])

    def test_invalid_encoding_does_not_echo_input(self):
        with tempfile.TemporaryDirectory() as directory:
            environment = self.environment(directory)
            environment["SIGNING_KEYSTORE_B64"] = "invalid fixture!"
            with self.assertRaises(SystemExit) as failure:
                builder.build_signed_release(environment)
            self.assertNotIn(environment["SIGNING_KEYSTORE_B64"], str(failure.exception))
            self.assertEqual(list(Path(directory).iterdir()), [])


class ApkVerificationTests(unittest.TestCase):
    digest = "a" * 64
    signature = "Number of signers: 1\nSigner #1 certificate SHA-256 digest: " + digest
    badging = "package: name='app.wakeupjh' versionCode='4' versionName='0.1.3'"

    def verify(self, signature=None, badging=None, digest=None, tag="v0.1.3"):
        return verifier.verify_metadata(self.signature if signature is None else signature, self.badging if badging is None else badging, self.digest if digest is None else digest, tag)

    def test_expected_fixed_certificate_and_version(self):
        self.assertEqual(self.verify(), self.digest)

    def test_build_tools_37_output(self):
        self.assertEqual(self.verify(signature="Verifies\nNumber of signers: 1\nV2 Signer: certificate SHA-256 digest: " + self.digest), self.digest)

    def test_same_certificate_across_schemes(self):
        self.assertEqual(self.verify(signature="Number of signers: 1\nV2 Signer: certificate SHA-256 digest: " + self.digest + "\nV3 Signer: certificate SHA-256 digest: " + self.digest), self.digest)

    def test_missing_signer_count_rejected(self):
        with self.assertRaises(ValueError):
            self.verify(signature=self.signature.replace("Number of signers: 1\n", ""))

    def test_multiple_signer_count_rejected_even_with_same_fingerprint(self):
        with self.assertRaises(ValueError):
            self.verify(signature=self.signature.replace("Number of signers: 1", "Number of signers: 2"))

    def test_wrong_certificate_rejected(self):
        with self.assertRaises(ValueError):
            self.verify(digest="b" * 64)

    def test_extra_signer_rejected(self):
        with self.assertRaises(ValueError):
            self.verify(signature=self.signature + "\nSigner #2 certificate SHA-256 digest: " + self.digest)

    def test_debuggable_rejected(self):
        with self.assertRaises(ValueError):
            self.verify(badging=self.badging + "\napplication-debuggable")

    def test_wrong_package_or_version_rejected(self):
        for badging in (self.badging.replace("app.wakeupjh", "app.other"), self.badging.replace("0.1.3", "0.1.2")):
            with self.subTest(badging=badging), self.assertRaises(ValueError):
                self.verify(badging=badging)

    def test_invalid_tag_or_fingerprint_rejected(self):
        for tag in ("v0.1.3-beta", "unexpected", "v0.1.3;false"):
            with self.subTest(tag=tag), self.assertRaises(ValueError):
                self.verify(tag=tag)
        with self.assertRaises(ValueError):
            self.verify(digest="not a fingerprint")


class WorkflowContractTests(unittest.TestCase):
    def test_pr_ci_is_read_only_and_contains_no_signing_secrets(self):
        ci = (ROOT / ".github/workflows/ci.yml").read_text()
        self.assertIn("pull_request:", ci)
        self.assertIn("contents: read", ci)
        self.assertNotIn("contents: write", ci)
        self.assertNotIn("secrets.", ci)
        self.assertNotIn("SIGNING_", ci)
        self.assertIn("assembleDebug testDebugUnitTest lintDebug", ci)

    def test_secrets_exist_only_in_dedicated_tag_signing_step(self):
        release = (ROOT / ".github/workflows/release.yml").read_text()
        self.assertNotIn("pull_request:", release)
        self.assertIn("github.event_name == 'push'", release)
        self.assertIn("github.repository == 'jpch/wake-up-jh'", release)
        self.assertIn("git merge-base --is-ancestor HEAD origin/main", release)
        before, signing = release.split("      - name: Build signed release\n")
        signing, after = signing.split("      - name: Verify fixed certificate and release metadata\n")
        self.assertNotIn("secrets.", before + after)
        for name in builder.REQUIRED:
            self.assertEqual(signing.count("secrets." + name), 1)
        self.assertIn("python3 scripts/verify_release_apk.py", after)
        self.assertIn("--latest", after)
        self.assertNotIn("--prerelease", after)
        self.assertNotIn("-debug.apk", after)
        self.assertIn("sha256sum", after)

    def test_actions_are_commit_pinned_and_checkout_drops_credentials(self):
        for name in ("ci.yml", "release.yml"):
            workflow = (ROOT / ".github/workflows" / name).read_text()
            actions = re.findall(r"uses: (\S+)", workflow)
            self.assertTrue(actions)
            for action in actions:
                self.assertRegex(action, r"@([a-f0-9]{40})$")
            self.assertIn("persist-credentials: false", workflow)

    def test_gradle_does_not_fall_back_to_debug_signing(self):
        gradle = (ROOT / "app/build.gradle.kts").read_text()
        self.assertIn("SIGNING_REQUIRED", gradle)
        self.assertIn("throw GradleException", gradle)
        self.assertIn("isDebuggable = false", gradle)
        self.assertNotIn('signingConfigs.getByName("debug")', gradle)
        self.assertIn('if (hasReleaseSigning) signingConfig = signingConfigs.getByName("fixedRelease")', gradle)
