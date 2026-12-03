import importlib.util
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("verify_release_apk", ROOT / "scripts" / "verify_release_apk.py")
verifier = importlib.util.module_from_spec(spec)
spec.loader.exec_module(verifier)


def dump(*descriptors, filler=120):
    classes = ["app/wakeupjh/Filler%d;" % i for i in range(filler)] + list(descriptors)
    return "".join("Class #%d            -\n  Class descriptor  : 'L%s'\n  Access flags      : 0x0001 (PUBLIC)\n" % (i, d) for i, d in enumerate(classes))


class ReleaseDexTests(unittest.TestCase):
    def test_clean_dex_passes(self):
        self.assertEqual(122, verifier.verify_dex(dump("com/pedro/encoder/video/VideoEncoder;", "app/wakeupjh/RtspServer;")))

    def test_client_sockets_microphone_and_ktor_are_rejected(self):
        for forbidden in ("com/pedro/common/socket/java/TcpStreamSocket;", "com/pedro/encoder/input/audio/MicrophoneManager;", "io/ktor/network/sockets/Socket;"):
            with self.assertRaises(ValueError, msg=forbidden):
                verifier.verify_dex(dump(forbidden))

    def test_empty_or_unparseable_output_is_not_trusted(self):
        for output in ("", "dexdump: failure", dump(filler=3)):
            with self.assertRaises(ValueError):
                verifier.verify_dex(output)


if __name__ == "__main__":
    unittest.main()
