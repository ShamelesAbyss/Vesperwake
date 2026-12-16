"""Host-only checks for the release capture transport, not Android or scene verification."""
import hashlib
import json
from pathlib import Path
import struct
import tempfile
import unittest
import zlib

from assemble_official_release import APK, CERT, GAME, PKG, SAVE, assemble
from smoke_official_apk import save_capture
from verify_android_capture_png import SIGNATURE


def chunk(kind, payload):
    return struct.pack(">I", len(payload)) + kind + payload + struct.pack(">I", zlib.crc32(kind + payload))


HEADER = SIGNATURE + chunk(b"IHDR", struct.pack(">IIBBBBB", 4, 4, 8, 6, 0, 0, 0))
ROWS = (b"\x00" + b"\x99\x66\xcc\xff" * 4) * 4
IDAT = chunk(b"IDAT", zlib.compress(ROWS))
TEXT = chunk(b"tEXt", b"fixture\x00" + b"x" * 540)
VALID = HEADER + TEXT + IDAT + chunk(b"IEND", b"")
# The original gates would accept this intact signature, IHDR, and >512 bytes.
TRUNCATED = VALID[:-7]
assert len(TRUNCATED) > 512 and TRUNCATED[:33] == VALID[:33]


class OfficialCaptureGateTests(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.root = Path(work.name)
        self.device = self.root / "device"
        self.signed = self.root / "signed"
        self.output = self.root / "ready"
        self.note = self.root / "note.md"
        self.device.mkdir()
        self.signed.mkdir()
        self.note.write_text("# Test notes\n\n## In memory\nOpaque memorial fixture\n")

    def test_smoke_rejects_header_plausible_truncation(self):
        for image in (GAME, SAVE):
            with self.subTest(image=image):
                path = self.device / image
                with self.assertRaisesRegex(RuntimeError, f"Invalid Android capture {image}"):
                    save_capture(path, TRUNCATED)
                self.assertFalse(path.exists())
                save_capture(path, VALID)
                self.assertEqual(path.read_bytes(), VALID)

    def test_assembler_requires_both_complete_captures(self):
        sha = "a" * 40
        payload = b"not an APK, fixture for the prior signing gate's verified result"
        apk_hash = hashlib.sha256(payload).hexdigest()
        (self.signed / APK).write_bytes(payload)
        (self.signed / "SOURCE-COMMIT.txt").write_text(sha)
        metadata = dict(sha256=apk_hash, certificate_sha256=CERT, package=PKG, version_code=1,
                        version_name="0.0.1", distribution="release", file=APK, bytes=len(payload),
                        debuggable=False)
        (self.signed / "APK-QUALIFICATION.json").write_text(json.dumps(metadata))
        runtime = dict(sha256=apk_hash, package=PKG, seed=8, instrumented=False, physical_device=False,
                       before=[1, 2], moved=[2, 2], restored=[2, 2])
        (self.device / "signed-runtime.json").write_text(json.dumps(runtime))
        (self.device / "official-smoke.log").write_text("SIGNED_ANDROID_STAGE: SIGNED_ANDROID_SMOKE_PASS\n")
        for image in (GAME, SAVE):
            with self.subTest(image=image):
                for filename in (GAME, SAVE):
                    (self.device / filename).write_bytes(TRUNCATED if filename == image else VALID)
                with self.assertRaisesRegex(SystemExit, f"Invalid signed capture {image}"):
                    assemble(self.signed, self.device, self.note, self.output, sha, "123")
                self.assertFalse(self.output.exists())
        for filename in (GAME, SAVE):
            (self.device / filename).write_bytes(VALID)
        assemble(self.signed, self.device, self.note, self.output, sha, "123")
        for filename in (GAME, SAVE):
            self.assertEqual((self.output / filename).read_bytes(), VALID)
