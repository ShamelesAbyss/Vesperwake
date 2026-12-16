#!/usr/bin/env python3
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile
from verify_apk import inspect_archive, inspect_text, SELF_PERMISSION, GENESIS_PREVIEW

CERT = "ab" * 32
BADGING = "package: name='com.shamelessabyss.vesperwake' versionCode='1' versionName='0.1.0'\n"
DEBUG = BADGING + "application-debuggable\n"
SIG = f"Signer #1 certificate SHA-256 digest: {CERT}\n"

class Qualification(unittest.TestCase):
    def test_standard_packaging_is_kotlin_canvas_with_procedural_audio(self):
        with TemporaryDirectory() as path:
            apk = Path(path) / "sample.apk"
            for extra in (None, "lib/arm64-v8a/libvulkan.so", "lib/x86_64/libWSI.SO",
                          "assets/atlas.spv", "assets/audio/theme.OGG", "res/raw-en/wind.m4a"):
                with self.subTest(extra=extra), ZipFile(apk, "w") as archive:
                    archive.writestr("AndroidManifest.xml", b"test")
                    archive.writestr("classes.dex", b"test")
                    archive.writestr("res/drawable/logo.png", b"test")
                    if extra:
                        archive.writestr(extra, b"test")
                if extra:
                    with self.assertRaises(ValueError):
                        inspect_archive(apk)
                else:
                    inspect_archive(apk)

    def test_debug(self):
        self.assertEqual(inspect_text(DEBUG, "", SIG, "debug")["certificate_sha256"], CERT)

    def test_genesis_preview_is_distinct_and_never_release(self):
        art = DEBUG.replace("com.shamelessabyss.vesperwake", GENESIS_PREVIEW, 1)
        label = "application-label:'Vesperwake Genesis Preview'\n"
        self.assertEqual(inspect_text(art + label, "", SIG, "preview")["package"], GENESIS_PREVIEW)
        for invalid in (art, DEBUG + label, art.replace("application-debuggable\n", "") + label):
            with self.assertRaises(ValueError):
                inspect_text(invalid, "", SIG, "preview")
        with self.assertRaises(ValueError):
            inspect_text(art + label, "", SIG, "release", CERT)

    def test_owner_pin(self):
        self.assertEqual(inspect_text(BADGING, "", SIG, "release", CERT.upper())["version_code"], 1)
        for pin in (None, "cd" * 32):
            with self.assertRaises(ValueError):
                inspect_text(BADGING, "", SIG, "release", pin)

    def test_no_debug_release(self):
        with self.assertRaises(ValueError):
            inspect_text(DEBUG, "", SIG, "release", CERT)
        with self.assertRaises(ValueError):
            inspect_text(BADGING, "", SIG + "Signer #1 certificate DN: CN=Android Debug", "release", CERT)

    def test_experimental_and_permission_rejections(self):
        for manifest in ("E: instrumentation", "A: android:name='.WsiPreviewActivity'"):
            with self.assertRaises(ValueError):
                inspect_text(DEBUG, manifest, SIG, "debug")
        with self.assertRaises(ValueError):
            inspect_text(DEBUG + "uses-permission: name='android.permission.INTERNET'\n", "", SIG, "debug")

    def test_self_permission_requires_signature_protection(self):
        metadata = DEBUG + f"uses-permission: name='{SELF_PERMISSION}'\n"
        xml = f'    E: permission (line=12)\n      A: android:name(0x1)="{SELF_PERMISSION}"\n      A: android:protectionLevel(0x2)=(type 0x11)0x2\n'
        self.assertEqual(inspect_text(metadata, xml, SIG, "debug")["requested_permissions"], [SELF_PERMISSION])
        with self.assertRaises(ValueError):
            inspect_text(metadata, xml.replace("(type 0x11)0x2","(type 0x11)0x0"), SIG, "debug")

    def test_android_document_picker_does_not_package_a_provider(self):
        startup = (
            '      E: provider (line=44)\n'
            '        A: android:name(0x01010003)="androidx.startup.InitializationProvider" '
            '(Raw: "androidx.startup.InitializationProvider")\n'
            '        A: android:exported(0x01010010)=(type 0x12)0x0\n'
            '        A: android:authorities(0x01010018)="com.shamelessabyss.vesperwake.androidx-startup" '
            '(Raw: "com.shamelessabyss.vesperwake.androidx-startup")\n'
            '        E: meta-data (line=48)\n'
            '          A: android:name(0x01010003)="androidx.profileinstaller.ProfileInstallerInitializer"\n'
        )
        self.assertEqual(inspect_text(BADGING, startup, SIG, "release", CERT)["version_code"], 1)
        for manifest in (
            startup.replace("androidx.startup.InitializationProvider", "test.FixtureDocumentsProvider"),
            startup.replace("(type 0x12)0x0", "(type 0x12)0xffffffff"),
            startup.replace('vesperwake.androidx-startup','vesperwake.share'),
            startup + startup,
            startup + '        E: grant-uri-permission (line=50)\n',
            startup + '        E: path-permission (line=50)\n',
            startup + '        A: android:grantUriPermissions(0x0101001b)=(type 0x12)0xffffffff\n',
            startup.replace('        A: android:exported','          A: android:exported'),
        ):
            with self.subTest(manifest=manifest), self.assertRaises(ValueError):
                inspect_text(BADGING, manifest, SIG, "release", CERT)

    def test_missing_and_multiple_signers_rejected(self):
        for signatures in ("", SIG + SIG):
            with self.assertRaises(ValueError):
                inspect_text(DEBUG, "", signatures, "debug")

if __name__ == "__main__":
    unittest.main()
