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
      A: {NAMESPACE}allowBackup(0x01010280)=false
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

    def test_expedition_only_qualifies_with_its_exact_identity(self):
        expedition = BADGING.replace(v.APP, v.EXPEDITION_APP).replace(
            "0.0.3-eidolith-candidate.dev", v.EXPEDITION_VERSION[2])
        v.badging(expedition, expedition=True)
        with self.assertRaises(v.Rejected):
            v.badging(expedition)
        with self.assertRaises(v.Rejected):
            v.badging(BADGING, expedition=True)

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

    def test_implicit_activity_and_alias_do_not_pass(self):
        for node in ('activity', 'activity-alias', 'service', 'receiver', 'provider'):
            with self.subTest(node=node), self.assertRaises(v.Rejected):
                v.manifest(MANIFEST + f'      E: {node}\n'
                           f'        A: {NAMESPACE}name(0x01010003)="unapproved.Component"\n')

    def test_expected_androidx_entries_are_guarded(self):
        android_x = f'''
      E: provider
        A: {NAMESPACE}name(0x01010003)="androidx.startup.InitializationProvider"
        A: {NAMESPACE}exported(0x01010010)=false
        A: {NAMESPACE}authorities(0x01010018)="{v.APP}.androidx-startup"
      E: receiver
        A: {NAMESPACE}name(0x01010003)="androidx.profileinstaller.ProfileInstallReceiver"
        A: {NAMESPACE}exported(0x01010010)=true
        A: {NAMESPACE}permission(0x01010006)="android.permission.DUMP"
'''
        v.manifest(MANIFEST + android_x)
        with self.assertRaises(v.Rejected):
            v.manifest(MANIFEST + android_x.replace("android.permission.DUMP", "android.permission.INTERNET"))
        with self.assertRaises(v.Rejected):
            v.manifest(MANIFEST + android_x.replace(v.APP + ".androidx-startup", "unapproved"))
        with self.assertRaises(v.Rejected):
            v.manifest(MANIFEST + android_x.replace("      E: receiver", "        E: grant-uri-permission\n      E: receiver"))

        with self.assertRaises(v.Rejected):
            v.manifest(MANIFEST + android_x.replace("      E: receiver",
                       f"        A: {NAMESPACE}grantUriPermissions(0x0101001b)=true\n      E: receiver"))
        with self.assertRaises(v.Rejected):
            v.manifest(MANIFEST + android_x.replace("      E: receiver",
                       "        E: meta-data\n        E: path-permission\n      E: receiver"))

    def test_no_backup_and_vendor_no_test_only(self):
        with self.assertRaises(v.Rejected):
            v.manifest(MANIFEST.replace("allowBackup(0x01010280)=false", "allowBackup(0x01010280)=true"))
        with self.assertRaises(v.Rejected):
            v.manifest(MANIFEST.replace(f"      A: {NAMESPACE}allowBackup(0x01010280)=false\n", ""))
        with self.assertRaises(v.Rejected):
            v.manifest(MANIFEST + f"      A: {NAMESPACE}testOnly(0x01010272)=true\n")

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
