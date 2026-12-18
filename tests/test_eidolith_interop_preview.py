# SPDX-License-Identifier: Apache-2.0
import importlib.util
from pathlib import Path
import struct
import tempfile
import unittest
from unittest.mock import patch
from xml.etree.ElementTree import fromstring
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("interop", ROOT / "tools/qualify_eidolith_interop_preview.py")
interop = importlib.util.module_from_spec(spec)
spec.loader.exec_module(interop)
PROOF = interop.DEFAULT_LAUNCHER
LIB = "lib/arm64-v8a/libvesper_wsi.so"
RUST = "lib/arm64-v8a/libvesper_eidolith_lab.so"
SYMBOLS = ["Java_example_nativeBegin", "Java_example_nativeBeginTerrain"]
CERT = 'a' * 64
MANIFEST = f'''<manifest xmlns:android="http://schemas.android.com/apk/res/android"
 package="{interop.PACKAGE}" android:versionName="0.2.0-eidolith-interop.dev">
 <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="35" />
 <uses-permission android:name="{interop.PACKAGE}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"/>
 <application android:allowBackup="false" android:debuggable="true">
 <activity android:name="{PROOF}" android:exported="true">
   <intent-filter>
     <action android:name="android.intent.action.MAIN" />
     <category android:name="android.intent.category.LAUNCHER" />
   </intent-filter>
 </activity>
 </application></manifest>'''
SIGNER = ("Verified using v2 scheme (APK Signature Scheme v2): true\n"
          "Signer #1 certificate DN: C=US, O=Android, CN=Android Debug\n"
          f"Signer #1 certificate SHA-256 digest: {CERT}\n")

def elf(machine=183, symbols=()):
    header = bytearray(64)
    header[:6] = bytes((127,69,76,70,2,1))
    struct.pack_into("<HH", header, 16, 3, machine)
    return bytes(header) + bytes([0]).join(x.encode() for x in symbols) + bytes([0])

class TestStandalone(unittest.TestCase):
    def setUp(self):
        tmp=tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dir=Path(tmp.name)

    def packed(self, filename, entries=None):
        p=self.dir / filename
        if entries is None:
            entries={LIB:elf(symbols=SYMBOLS), RUST:elf(), "classes.dex":PROOF.encode()}
        with ZipFile(p, "w") as z:
            for name,data in entries.items():
                z.writestr(name,data)
        return p

    def test_manifest_policy(self):
        each = {
          "internet": MANIFEST.replace("<application ", '<uses-permission android:name="android.permission.INTERNET"/><application '),
          "storage": MANIFEST.replace("<application ", '<uses-permission-sdk-23 android:name="android.permission.READ_EXTERNAL_STORAGE"/><application '),
          "production": MANIFEST.replace(interop.PACKAGE, interop.BASE),
          "test-only": MANIFEST.replace('<application ', '<application android:testOnly="true" '),
          "instrumentation": MANIFEST.replace("<application ", '<instrumentation android:name="Bad"/><application '),
          "launcher-disabled": MANIFEST.replace(f'<activity android:name="{PROOF}"',f'<activity android:enabled="false" android:name="{PROOF}"'),
          "game-component": MANIFEST.replace("</application>", f'<activity android:name="{interop.BASE}.MainActivity" android:exported="false" /></application>'),
          "other-launcher": MANIFEST.replace(f'android:name="{PROOF}"','android:name="wrong.launcher.Activity"'),
          "unprotected-export": MANIFEST.replace("</application>", '<receiver android:name="unsafe.Export" android:exported="true" /></application>'),
          "shared-uid": MANIFEST.replace("<manifest ", '<manifest android:sharedUserId="android.uid.system" '),
          "cleartext": MANIFEST.replace("<application ", '<application android:usesCleartextTraffic="true" '),
          "backup": MANIFEST.replace('android:allowBackup="false"', 'android:allowBackup="true"'),
          "additional-filter": MANIFEST.replace('</activity>', '<intent-filter><action android:name="android.intent.action.VIEW" /></intent-filter></activity>'),
          "wrong-version": MANIFEST.replace("0.2.0-eidolith-interop.dev","0.0.2"),
        }
        self.assertEqual(interop.manifest_launcher(fromstring(MANIFEST), PROOF),
                         [interop.PACKAGE + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"])
        for case,test in each.items():
            with self.subTest(case=case), self.assertRaises(ValueError):
                interop.manifest_launcher(fromstring(test), PROOF)

    def test_single_apk_signer_native_and_isolation(self):
        p=self.packed("pass.apk")
        with patch.object(interop, "command", side_effect=[MANIFEST,SIGNER]):
            summary=interop.verify_standalone(p,"analyzer","signer",PROOF,LIB,SYMBOLS)
            self.assertEqual(summary["debug_certificate_sha256"],CERT)
            self.assertEqual(summary["app_sha256"],interop.app_sha(p))
        for label, entries in {
          "wrong ELF": {LIB:elf(machine=62,symbols=SYMBOLS),RUST:elf(),"classes.dex":PROOF.encode()},
          "mixed ABI": {LIB:elf(symbols=SYMBOLS),RUST:elf(),"lib/x86_64/libextra.so":elf(),"classes.dex":PROOF.encode()},
          "missing sentinel": {LIB:elf(symbols=[SYMBOLS[1]]),RUST:elf(),"classes.dex":PROOF.encode()},
          "absent launcher": {LIB:elf(symbols=SYMBOLS),RUST:elf(),"classes.dex":b"wrong"},
          "cinematic": {LIB:elf(symbols=SYMBOLS),RUST:elf(),"classes.dex":PROOF.encode(),"assets/opening.mp4":b"not needed"},
        }.items():
            candidate=self.packed("failed.apk",entries)
            with self.subTest(label=label), patch.object(interop, "command", return_value=MANIFEST), self.assertRaises(ValueError):
                interop.verify_standalone(candidate,"analyzer","signer",PROOF,LIB,SYMBOLS)
        for bad_signer in (SIGNER.replace("Android Debug","owner production key"),SIGNER.replace(": true",": false")):
            with self.subTest(bad_signer=bad_signer), patch.object(interop,"command",side_effect=[MANIFEST,bad_signer]), self.assertRaises(ValueError):
                interop.verify_standalone(p,"analyzer","signer",PROOF,LIB,SYMBOLS)
        ordinary=MANIFEST.replace(interop.PACKAGE,interop.BASE).replace(PROOF,interop.BASE+".AwakeningActivity")
        with patch.object(interop,"command",return_value=ordinary):
            interop.verify_excluded(self.packed("stock.apk",{"classes.dex":b"normal"}),"analyzer",interop.BASE)
            with self.assertRaises(ValueError):
                interop.verify_excluded(p,"analyzer",interop.BASE)

if __name__=='__main__':
    unittest.main()
