# SPDX-License-Identifier: Apache-2.0
from pathlib import Path
import sys
import tempfile
import unittest
import zipfile
from unittest.mock import patch
import hashlib
import struct

sys.path.insert(0, str(Path(__file__).parent))
import verify_eidolith_candidate_preview as v

NAMESPACE = "http://schemas.android.com/apk/res/android:"
MANIFEST = f'''
    E: application
      E: activity
        A: {NAMESPACE}name(0x01010003)="{v.PKG}.AwakeningActivity" (Raw: "{v.PKG}.AwakeningActivity")
        A: {NAMESPACE}exported(0x01010010)=true
      E: activity
        A: {NAMESPACE}name(0x01010003)="{v.PKG}.MainActivity" (Raw: "{v.PKG}.MainActivity")
        A: {NAMESPACE}exported(0x01010010)=false
'''
BADGING = f"""package: name='{v.APP}' versionCode='2' versionName='0.0.3-eidolith-candidate.dev'
minSdkVersion:'26'
targetSdkVersion:'35'
uses-permission: name='{v.APP}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'
launchable-activity: name='{v.PKG}.AwakeningActivity'
application-debuggable
"""


class Preview(unittest.TestCase):
    def test_normal_launcher_only(self):
        v.manifest(MANIFEST)
        v.badging(BADGING)

    def test_unisolated_build(self):
        with self.assertRaises(v.Rejected):
            v.badging(BADGING.replace(v.APP, v.PKG))

    def test_debug_manifest_permission(self):
        with self.assertRaises(v.Rejected):
            v.badging(BADGING + "uses-permission: name='android.permission.INTERNET'\n")

    def test_gameplay_cannot_be_externally_opened(self):
        with self.assertRaises(v.Rejected):
            v.manifest(MANIFEST.replace("=false", "=true"))

    def test_runner_cannot_be_packaged(self):
        with self.assertRaises(v.Rejected):
            v.manifest(MANIFEST + "\n    E: instrumentation (line=15)")

    def test_duplicate_component_is_rejected(self):
        with self.assertRaises(v.Rejected):
            v.manifest(MANIFEST + MANIFEST)

    def test_native_and_film_contract(self):
        data = bytearray(120)
        data[:7] = b"\x7fELF\x02\x01\x01"
        struct.pack_into("<HH", data, 16, 3, 183)
        struct.pack_into("<Q", data, 32, 64)
        struct.pack_into("<HH", data, 54, 56, 1)
        struct.pack_into("<IIQQQQQQ", data, 64, 1, 5, 0, 0, 0, len(data), len(data), 16384)
        film = b"unchanged fixture"
        with tempfile.TemporaryDirectory() as root, patch.multiple(
            v, FILM_BYTES=len(film), FILM_SHA=hashlib.sha256(film).hexdigest(),
        ):
            apk = Path(root) / "fixture.apk"
            with zipfile.ZipFile(apk, "w") as out:
                out.writestr(v.FILM, film)
                out.writestr("lib/arm64-v8a/" + v.LIBRARY, data)
            self.assertEqual(v.apk_payload(apk, "arm64-v8a"), 1)
            with self.assertRaises(v.Rejected):
                v.apk_payload(apk, "x86_64")
            with zipfile.ZipFile(apk, "a") as out:
                out.writestr("lib/arm64-v8a/libvesper_eidolith_lab.so", data)
            with self.assertRaises(v.Rejected):
                v.apk_payload(apk, "arm64-v8a")


if __name__ == "__main__":
    unittest.main()
