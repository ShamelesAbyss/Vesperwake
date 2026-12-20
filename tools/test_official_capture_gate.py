"""Host-only checks for the release capture transport, not Android or scene verification."""
import hashlib
import json
from copy import deepcopy
from pathlib import Path
import struct
import tempfile
import unittest
import xml.etree.ElementTree as ET
import zlib

from assemble_official_release import APK, CERT, PKG, assemble
from official_capture_metadata import GAME, SAVE
from smoke_official_apk import find, save_capture, trailmark_coordinate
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
RESTORED = (SIGNATURE + chunk(b"IHDR", struct.pack(">IIBBBBB", 4, 3, 8, 6, 0, 0, 0))
            + TEXT + chunk(b"IDAT", zlib.compress(ROWS[:51])) + chunk(b"IEND", b""))
ALTERED = HEADER + chunk(b"tEXt", b"fixture\x00other") + IDAT + chunk(b"IEND", b"")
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
                descriptor=save_capture(path, VALID)
                self.assertEqual(descriptor, self.descriptor(VALID, 4, 4))
                self.assertEqual(path.read_bytes(), VALID)

    @staticmethod
    def descriptor(data, width, height):
        return dict(sha256=hashlib.sha256(data).hexdigest(), width=width, height=height)

    def evidence(self):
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
                       before=[1, 2], moved=[2, 2], restored=[2, 2],
                       source_commit=sha, workflow_run="123",
                       captures={"gameplay":self.descriptor(VALID, 4, 4),
                                 "restored_slot":self.descriptor(RESTORED, 4, 3)})
        self.write_runtime(runtime)
        (self.device / "official-smoke.log").write_text("SIGNED_ANDROID_STAGE: SIGNED_ANDROID_SMOKE_PASS\n")
        (self.device / GAME).write_bytes(VALID)
        (self.device / SAVE).write_bytes(RESTORED)
        return sha,runtime

    def write_runtime(self, runtime):
        (self.device / "signed-runtime.json").write_text(json.dumps(runtime))

    def run_assembler(self, sha):
        assemble(self.signed, self.device, self.note, self.output, sha, "123")

    def test_assembler_requires_both_complete_captures(self):
        sha,_=self.evidence()
        for image in (GAME, SAVE):
            with self.subTest(image=image):
                for filename,payload in [(GAME,VALID),(SAVE,RESTORED)]:
                    (self.device / filename).write_bytes(TRUNCATED if filename == image else payload)
                with self.assertRaisesRegex(SystemExit, f"Invalid signed capture {image}"):
                    self.run_assembler(sha)
                self.assertFalse(self.output.exists())

    def test_active_world_status_can_be_observed_but_not_selected(self):
        title=ET.Element("node",{"text":"Expeditions","enabled":"true"})
        active=ET.Element("node",{"text":"World 1 · seed 8 · active","enabled":"false"})
        original=ET.Element("node",{"text":"Original world · default seed","enabled":"true"})
        nodes=[title,active,original]
        self.assertIsNone(find(nodes,"World 1 · seed 8 · active"))
        self.assertIs(find(nodes,"World 1 · seed 8 · active",enabled=False),active)
        self.assertIsNone(find([title],"Original world",prefix=True,enabled=None))
        self.assertIs(find(nodes,"Original world",prefix=True,enabled=None),original)

    def test_current_trailmark_label_is_observed_without_removal(self):
        self.assertEqual(trailmark_coordinate("Trailmark 2: -21, 7",2),(-21,7))
        self.assertEqual(trailmark_coordinate("Trailmark 2: -21, 7 · following",2),(-21,7))
        for malformed in ("Remove trailmark 2: -21, 7", "Trailmark 20: -21, 7", "Trailmark 2: 7"):
            with self.assertRaisesRegex(RuntimeError,"Unexpected trailmark row"):
                trailmark_coordinate(malformed,2)

    def test_exact_readback_and_roles(self):
        sha,runtime=self.evidence()
        for game,save,message in (
            (RESTORED,VALID,"differs from runtime role gameplay"),
            (ALTERED,RESTORED,"differs from runtime role gameplay"),
            (VALID,ALTERED,"differs from runtime role restored_slot"),
        ):
            with self.subTest(message=message):
                (self.device / GAME).write_bytes(game)
                (self.device / SAVE).write_bytes(save)
                with self.assertRaisesRegex(SystemExit,message):
                    self.run_assembler(sha)
                self.assertFalse(self.output.exists())
        (self.device / GAME).write_bytes(VALID)
        (self.device / SAVE).write_bytes(RESTORED)
        for key,bad,message in (
            ("source_commit","b"*40,"Missing matching"),
            ("workflow_run","124","Missing matching"),
            ("captures",{"gameplay":runtime["captures"]["gameplay"]},"Missing exact signed capture roles"),
            ("captures",dict(runtime["captures"], gameplay=self.descriptor(VALID, 3, 4)),
             "differs from runtime role gameplay"),
        ):
            with self.subTest(key=key, message=message):
                altered=deepcopy(runtime)
                altered[key]=bad
                self.write_runtime(altered)
                with self.assertRaisesRegex(SystemExit,message):
                    self.run_assembler(sha)
                self.assertFalse(self.output.exists())
        (self.device / SAVE).write_bytes(VALID)
        duplicated=deepcopy(runtime)
        duplicated["captures"]["restored_slot"]=duplicated["captures"]["gameplay"]
        self.write_runtime(duplicated)
        with self.assertRaisesRegex(SystemExit,"roles must be distinct"):
            self.run_assembler(sha)
        self.assertFalse(self.output.exists())
        self.write_runtime(runtime)
        (self.device / SAVE).write_bytes(RESTORED)
        self.run_assembler(sha)
        self.assertEqual((self.output/GAME).read_bytes(),VALID)
        self.assertEqual((self.output/SAVE).read_bytes(),RESTORED)
        self.assertEqual(json.loads((self.output/"signed-runtime.json").read_text()),runtime)

class VulkanLaunchProof(unittest.TestCase):
    def test_accepts_only_current_proven_vulkan(self):
        from smoke_official_apk import VULKAN_PROOF

        ready = ("EIDOLITH backend: DIRECT_VULKAN (proven=true, epoch=3, gen=2, "
                 "genFrames=100, totalFrames=100, gpu_us=unmeasured, acq=1us, "
                 "sub=1us, pres=1us, uncertain=false, reason=none)")
        self.assertIsNotNone(VULKAN_PROOF.search("Build: 0.0.3\n" + ready + "\nRenderer: LUMEN"))
        for old, new in (("DIRECT_VULKAN", "SURFACE_UNAVAILABLE"), ("proven=true", "proven=false"),
                         ("epoch=3", "epoch=0"), ("gen=2", "gen=0"), ("genFrames=100", "genFrames=0"),
                         ("uncertain=false", "uncertain=true"), ("reason=none", "reason=surface_detached")):
            with self.subTest(old=old):
                self.assertIsNone(VULKAN_PROOF.search(ready.replace(old, new)))
