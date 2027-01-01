#!/usr/bin/env python3
import hashlib
import re
import struct
import unittest
from unittest.mock import patch
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile, ZIP_DEFLATED, ZIP_STORED
from verify_apk import inspect_archive, inspect_text, SELF_PERMISSION, GENESIS_PREVIEW, PRISMA_PREVIEW, OPENING_ASSET, NATIVE_RELEASE_MEMBER

CERT = "ab" * 32
BADGING = "package: name='com.shamelessabyss.vesperwake' versionCode='1' versionName='0.1.0'\n"
DEBUG = BADGING + "application-debuggable\n"
SIG = f"Signer #1 certificate SHA-256 digest: {CERT}\n"

LAUNCHER = '''  E: manifest (line=2)
    E: application (line=17)
      E: activity (line=26)
        A: android:name(0x01010003)="com.shamelessabyss.vesperwake.MainActivity"
        A: android:exported(0x01010010)=(type 0x12)0xffffffff
        E: intent-filter (line=31)
          E: action (line=32)
            A: android:name(0x01010003)="android.intent.action.MAIN"
          E: category (line=34)
            A: android:name(0x01010003)="android.intent.category.LAUNCHER"
'''

class Qualification(unittest.TestCase):
    def test_production_badging_matches_gradle_and_signer(self):
        """Catch a stale version code before waiting for the Android build."""
        root = Path(__file__).resolve().parents[1]
        gradle = (root / "app/build.gradle.kts").read_text(encoding="utf8")
        code, = re.findall(r"versionCode\s*=\s*when\s*[{][^}]*?else\s*->\s*(\d+)\s*[}]", gradle)
        name, = re.findall(r'versionName\s*=\s*when\s*[{][^}]*?else\s*->\s*"([0-9.]+)"\s*[}]', gradle)
        self.assertEqual(name, "0.1.0" if int(code) == 133 else f"0.0.{code}")
        workflow = root / f".github/workflows/android-official-v0{int(code):02}.yml"
        package = f"package: name='com.shamelessabyss.vesperwake' versionCode='{code}' versionName='{name}'"
        self.assertIn(f'grep -Fq "{package}"', workflow.read_text(encoding="utf8"))
        signer = (root / "tools/sign_official_apk.sh").read_text(encoding="utf8")
        self.assertIn(f"{name}) readonly CODE={code} ;;", signer)
        declared = re.findall(r"^  0\.0\.(\d+)\) readonly CODE=(\d+) ;;$", signer, re.M)
        approved = (*range(1, 48), 50, 53, 62, 72, 84, 93, 111, 115, 116, 117, 118, 119, 120, 121, 122, 123, 124, 125, 126, 127, 128, 129, 130, 131, 132)
        self.assertEqual(declared, [(str(n), str(n)) for n in approved])
        self.assertRegex(signer, r"(?m)^  0\.1\.0\) readonly CODE=133 ;;$")

    def test_bower_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='116'").replace("0.1.0", "0.0.116")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.116", 116))
        for badging, sig in ((release.replace("'116'", "'0116'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_sorrel_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='117'").replace("0.1.0", "0.0.117")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.117", 117))
        for badging, sig in ((release.replace("'117'", "'0117'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_squall_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='118'").replace("0.1.0", "0.0.118")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.118", 118))
        for badging, sig in ((release.replace("'118'", "'0118'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_hedgerow_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='119'").replace("0.1.0", "0.0.119")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.119", 119))
        for badging, sig in ((release.replace("'119'", "'0119'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_homeward_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='120'").replace("0.1.0", "0.0.120")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.120", 120))
        for badging, sig in ((release.replace("'120'", "'0120'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_windfall_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='121'").replace("0.1.0", "0.0.121")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.121", 121))
        for badging, sig in ((release.replace("'121'", "'0121'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_diptych_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='122'").replace("0.1.0", "0.0.122")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.122", 122))
        for badging, sig in ((release.replace("'122'", "'0122'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_thimblewick_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='123'").replace("0.1.0", "0.0.123")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.123", 123))
        for badging, sig in ((release.replace("'123'", "'0123'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_gable_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='124'").replace("0.1.0", "0.0.124")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.124", 124))
        for badging, sig in ((release.replace("'124'", "'0124'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_foxglove_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='125'").replace("0.1.0", "0.0.125")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.125", 125))
        for badging, sig in ((release.replace("'125'", "'0125'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_buttonwood_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='126'").replace("0.1.0", "0.0.126")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.126", 126))
        for badging, sig in ((release.replace("'126'", "'0126'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_gillsong_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='127'").replace("0.1.0", "0.0.127")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.127", 127))
        for badging, sig in ((release.replace("'127'", "'0127'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_spindrift_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='128'").replace("0.1.0", "0.0.128")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.128", 128))
        for badging, sig in ((release.replace("'128'", "'0128'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_silkstep_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='129'").replace("0.1.0", "0.0.129")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.129", 129))
        for badging, sig in ((release.replace("'129'", "'0129'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_marquetry_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='130'").replace("0.1.0", "0.0.130")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.130", 130))
        for badging, sig in ((release.replace("'130'", "'0130'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_shuttle_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='131'").replace("0.1.0", "0.0.131")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.131", 131))
        for badging, sig in ((release.replace("'131'", "'0131'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_pastern_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='132'").replace("0.1.0", "0.0.132")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.132", 132))
        for badging, sig in ((release.replace("'132'", "'0132'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_wayside_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='115'").replace("0.1.0", "0.0.115")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.115", 115))
        for badging, sig in ((release.replace("'115'", "'0115'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

    def test_waymark_three_digit_badging_and_owner(self):
        release = BADGING.replace("versionCode='1'", "versionCode='111'").replace("0.1.0", "0.0.111")
        manifest = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0x0\n')
        record = inspect_text(release, manifest, SIG, "release", CERT)
        self.assertEqual((record["version_name"], record["version_code"]), ("0.0.111", 111))
        for badging, sig in ((release.replace("'111'", "'0111'"), SIG),
                             (release.replace("vesperwake'", "vesperwake.qa'"), SIG),
                             (release, SIG.replace(CERT, "c"*64))):
            with self.subTest(badging=badging, sig=sig), self.assertRaises(ValueError):
                inspect_text(badging, manifest, sig, "release", CERT)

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

    def test_x64_emulator_is_explicit_and_cannot_pass_release(self):
        from verify_apk import DEBUG_X64_MEMBER
        elf = bytearray(128)
        elf[:7] = b"\x7fELF\x02\x01\x01"
        struct.pack_into("<HHI", elf, 16, 3, 62, 1)
        struct.pack_into("<Q", elf, 32, 64)
        struct.pack_into("<HH", elf, 54, 56, 1)
        struct.pack_into("<IIQQQQQQ", elf, 64, 1, 5, 0, 0, 0, 128, 128, 16384)
        with TemporaryDirectory() as path:
            apk = Path(path) / "sample.apk"
            for present, cpu, extra in [(True, 62, False), (False, 62, False),
                                        (True, 183, False), (True, 62, True)]:
                struct.pack_into("<H", elf, 18, cpu)
                with ZipFile(apk, "w") as archive:
                    archive.writestr("AndroidManifest.xml", b"test")
                    archive.writestr("classes.dex", b"test")
                    if present:
                        archive.writestr(DEBUG_X64_MEMBER, elf)
                    if extra:
                        archive.writestr(NATIVE_RELEASE_MEMBER, elf)
                if present and cpu == 62 and not extra:
                    inspect_archive(apk, debug_x64=True)
                    with self.assertRaises(ValueError):
                        inspect_archive(apk)
                else:
                    with self.assertRaises(ValueError):
                        inspect_archive(apk, debug_x64=True)
                for debug in (True, False):
                    with self.assertRaises(ValueError):
                        inspect_archive(apk, native_release=True, debug_x64=debug)

    def test_nightfall_version_requires_arm_release_runtime(self):
        from verify_apk import uses_release_runtime
        for code in (*range(1, 48), 50, 53, 62, 72, 84, 93, 111, 115, 116, 117, 118, 119, 120, 121, 122, 123, 124, 125, 126, 127, 128, 129, 130, 131, 132):
            self.assertEqual(uses_release_runtime(f"0.0.{code}", code), code >= 3)
        self.assertTrue(uses_release_runtime("0.1.0", 133))
        for name, code in [("0.1.0", 132), ("0.1.0-qa", 133), ("0.1.0", 134),
                           ("0.0.133", 133), ("0.0.4", 3), ("0.0.3", 4), ("0.0.4-qa", 30046), ("0.0.5", 4), ("0.0.4", 5), ("0.0.5-qa", 5), ("0.0.6", 5), ("0.0.5", 6), ("0.0.7", 6), ("0.0.6", 7), ("0.0.8", 7), ("0.0.7", 8), ("0.0.8", 9), ("0.0.9", 8), ("0.0.9", 10), ("0.0.10", 9), ("0.0.10", 11), ("0.0.11", 10), ("0.0.11", 12), ("0.0.12", 11), ("0.0.12", 13), ("0.0.13", 12), ("0.0.13", 14), ("0.0.14", 13), ("0.0.14", 15), ("0.0.15", 14), ("0.0.15", 16), ("0.0.16", 15), ("0.0.16", 17), ("0.0.17", 16), ("0.0.17", 18), ("0.0.18", 17), ("0.0.18", 19), ("0.0.19", 18), ("0.0.19", 20), ("0.0.20", 19), ("0.0.20", 21), ("0.0.21", 20), ("0.0.21", 22), ("0.0.22", 21), ("0.0.22", 23), ("0.0.23", 22), ("0.0.23", 24), ("0.0.24", 23), ("0.0.24", 25), ("0.0.25", 24), ("0.0.25", 26), ("0.0.26", 25), ("0.0.26", 27), ("0.0.27", 26), ("0.0.27", 28), ("0.0.28", 27), ("0.0.28-qa", 28), ("0.0.28", 29), ("0.0.29", 28), ("0.0.29-qa", 29), ("0.0.29", 30), ("0.0.30", 29), ("0.0.30-qa", 30), ("0.0.30", 31), ("0.0.31", 30), ("0.0.31-qa", 31), ("0.0.31", 32), ("0.0.32", 31), ("0.0.32-qa", 32), ("0.0.32", 33), ("0.0.33", 32), ("0.0.33-qa", 33), ("0.0.33", 34), ("0.0.34", 33), ("0.0.34-qa", 34), ("0.0.34", 35), ("0.0.35", 34), ("0.0.35-qa", 35), ("0.0.35", 36), ("0.0.36", 35), ("0.0.36-qa", 36), ("0.0.36", 37), ("0.0.37", 36), ("0.0.37-qa", 37), ("0.0.37", 38), ("0.0.38", 37), ("0.0.38-qa", 38), ("0.0.38", 39), ("0.0.39", 38), ("0.0.39-qa", 39), ("0.0.39", 40), ("0.0.40", 39), ("0.0.40-qa", 40), ("0.0.40", 41), ("0.0.41", 40), ("0.0.41-qa", 41), ("0.0.41", 42), ("0.0.42", 41), ("0.0.42-qa", 42), ("0.0.42", 43), ("0.0.43", 42), ("0.0.43-qa", 43), ("0.0.43", 44), ("0.0.44", 43), ("0.0.44-qa", 44), ("0.0.44", 45), ("0.0.45", 44), ("0.0.45-qa", 45), ("0.0.45", 46), ("0.0.46", 45), ("0.0.46-qa", 46), ("0.0.46", 47), ("0.0.47", 46), ("0.0.47-qa", 47), ("0.0.47", 48), ("0.0.48", 47), ("0.0.48-qa", 48), ("0.0.48", 49), ("0.0.48", 48), ("0.0.49", 49), ("0.0.50", 49), ("0.0.50-qa", 50), ("0.0.50", 51), ("0.0.51", 51), ("0.0.52", 52), ("0.0.53", 50), ("0.0.53-qa", 53), ("0.0.53", 54), ("0.0.54", 54), ("0.0.55", 55), ("0.0.56", 56), ("0.0.57", 57), ("0.0.58", 58), ("0.0.59", 59), ("0.0.60", 60), ("0.0.61", 61), ("0.0.62", 53), ("0.0.62-qa", 62), ("0.0.62", 63), ("0.0.63", 63), ("0.0.64", 64), ("0.0.65", 65), ("0.0.66", 66), ("0.0.67", 67), ("0.0.68", 68), ("0.0.69", 69), ("0.0.70", 70), ("0.0.71", 71), ("0.0.72", 62), ("0.0.72-qa", 72), ("0.0.72", 73),
                           *((f"0.0.{i}", i) for i in range(73, 84)),
                           ("0.0.84", 72), ("0.0.84-qa", 84), ("0.0.84", 85), ("0.0.85", 85),
                           *((f"0.0.{i}", i) for i in range(86, 93)),
                           ("0.0.93", 84), ("0.0.93-qa", 93), ("0.0.93", 94), ("0.0.94", 94),
                           *((f"0.0.{i}", i) for i in range(95, 111)),
                           ("0.0.100", 93), ("0.0.93", 100), ("0.0.0100", 100),
                           ("0.0.100-qa", 100), ("0.0.100", 101),
                           ("0.0.111", 93), ("0.0.93", 111), ("0.0.0111", 111),
                           ("0.0.111-qa", 111), ("0.0.111", 112), ("0.0.112", 112),
                           ("0.0.113", 113), ("0.0.114", 114), ("0.0.115", 111),
                           ("0.0.115-qa", 115), ("0.0.0115", 115), ("0.0.111", 115), ("0.0.115", 116),
                           ("0.0.116", 115), ("0.0.116-qa", 116), ("0.0.0116", 116), ("0.0.116", 117),
                           ("0.0.117", 116), ("0.0.117-qa", 117), ("0.0.0117", 117), ("0.0.117", 118),
                           ("0.0.118", 117), ("0.0.118-qa", 118), ("0.0.0118", 118), ("0.0.118", 119),
                           ("0.0.119", 118), ("0.0.119-qa", 119), ("0.0.0119", 119), ("0.0.119", 120),
                           ("0.0.120", 119), ("0.0.120-qa", 120), ("0.0.0120", 120), ("0.0.120", 121),
                           ("0.0.121", 120), ("0.0.121-qa", 121), ("0.0.0121", 121), ("0.0.121", 122),
                           ("0.0.122", 121), ("0.0.122-qa", 122), ("0.0.0122", 122), ("0.0.122", 123),
                           ("0.0.123", 122), ("0.0.123-qa", 123), ("0.0.0123", 123), ("0.0.123", 124),
                           ("0.0.124", 123), ("0.0.124-qa", 124), ("0.0.0124", 124), ("0.0.124", 125),
                           ("0.0.125", 124), ("0.0.125-qa", 125), ("0.0.0125", 125), ("0.0.125", 126),
                           ("0.0.126", 125), ("0.0.126-qa", 126), ("0.0.0126", 126), ("0.0.126", 127),
                           ("0.0.127", 126), ("0.0.127-qa", 127), ("0.0.0127", 127), ("0.0.127", 128),
                           ("0.0.128", 127), ("0.0.128-qa", 128), ("0.0.0128", 128), ("0.0.128", 129),
                           ("0.0.129", 128), ("0.0.129-qa", 129), ("0.0.0129", 129), ("0.0.129", 130),
                           ("0.0.130", 129), ("0.0.130-qa", 130), ("0.0.0130", 130), ("0.0.130", 131),
                           ("0.0.131", 130), ("0.0.131-qa", 131), ("0.0.0131", 131), ("0.0.131", 132),
                           ("0.0.132", 131), ("0.0.132-qa", 132), ("0.0.0132", 132), ("0.0.132", 133)]:
            with self.assertRaises(ValueError):
                uses_release_runtime(name, code)

    def test_native_release_requires_exact_stored_aligned_aarch64_library(self):
        elf = bytearray(128)
        elf[:7] = b"\x7fELF\x02\x01\x01"
        struct.pack_into("<HHI", elf, 16, 3, 183, 1)
        struct.pack_into("<Q", elf, 32, 64)
        struct.pack_into("<HH", elf, 54, 56, 1)
        struct.pack_into("<IIQQQQQQ", elf, 64, 1, 5, 0, 0, 0, 128, 128, 16384)
        with TemporaryDirectory() as path:
            apk = Path(path) / "sample.apk"
            for name, codec, cpu, align, extra, valid in (
                (NATIVE_RELEASE_MEMBER, ZIP_STORED, 183, 16384, None, True),
                (NATIVE_RELEASE_MEMBER, ZIP_STORED, 62, 16384, None, False),
                (NATIVE_RELEASE_MEMBER, ZIP_STORED, 183, 4096, None, False),
                (NATIVE_RELEASE_MEMBER, ZIP_DEFLATED, 183, 16384, None, False),
                (None, ZIP_STORED, 183, 16384, None, False),
                (NATIVE_RELEASE_MEMBER, ZIP_STORED, 183, 16384, "lib/arm64-v8a/libunwanted.so", False),
            ):
                with self.subTest(name=name, codec=codec, cpu=cpu, align=align, extra=extra):
                    struct.pack_into("<H", elf, 18, cpu)
                    struct.pack_into("<Q", elf, 112, align)
                    with ZipFile(apk, "w") as archive:
                        archive.writestr("AndroidManifest.xml", b"test")
                        archive.writestr("classes.dex", b"test")
                        if name:
                            archive.writestr(name, elf, compress_type=codec)
                        if extra:
                            archive.writestr(extra, b"unrelated")
                    if valid:
                        inspect_archive(apk, native_release=True)
                        with self.assertRaises(ValueError):
                            inspect_archive(apk)
                    else:
                        with self.assertRaises(ValueError):
                            inspect_archive(apk, native_release=True)

    def test_awakening_packaging_requires_only_the_pinned_uncompressed_master(self):
        film = b"synthetic archive fixture"
        with TemporaryDirectory() as path, patch("verify_apk.OPENING_BYTES", len(film)), \
                patch("verify_apk.OPENING_SHA256", hashlib.sha256(film).hexdigest()):
            apk = Path(path) / "sample.apk"
            for asset, codec, additional, valid in (
                (film, ZIP_STORED, None, True),
                (film[::-1], ZIP_STORED, None, False),
                (film, ZIP_DEFLATED, None, False),
                (b"", ZIP_STORED, None, False),
                (film, ZIP_STORED, "assets/other.mp4", False),
                (None, ZIP_STORED, None, False),
            ):
                with ZipFile(apk, "w") as archive:
                    archive.writestr("AndroidManifest.xml", b"test")
                    archive.writestr("classes.dex", b"test")
                    if asset is not None:
                        archive.writestr(OPENING_ASSET, asset, compress_type=codec)
                    if additional:
                        archive.writestr(additional, b"unrelated")
                with self.subTest(asset=asset, codec=codec, additional=additional):
                    if valid:
                        inspect_archive(apk, opening=True)
                    else:
                        with self.assertRaises(ValueError):
                            inspect_archive(apk, opening=True)

    def test_rainline_requires_exact_seekable_pair_and_no_other_media(self):
        film=b"movie"
        tracks={"assets/well-of-stars.ogg":b"stars","assets/house-at-the-rainline.ogg":b"rain"}
        pins={k:(len(v),hashlib.sha256(v).hexdigest()) for k,v in tracks.items()}
        with TemporaryDirectory() as path, patch("verify_apk.OPENING_BYTES",len(film)), patch(
                "verify_apk.OPENING_SHA256",hashlib.sha256(film).hexdigest()), patch("verify_apk.RAINLINE",pins):
            apk=Path(path)/"test.apk"
            for case in ("correct","missing","changed","compressed","extra"):
                with ZipFile(apk,"w") as archive:
                    archive.writestr("AndroidManifest.xml",b"test")
                    archive.writestr("classes.dex",b"test")
                    archive.writestr(OPENING_ASSET,film)
                    for name,data in tracks.items():
                        if case=="missing" and "stars" in name:
                            continue
                        archive.writestr(name,data[::-1] if case=="changed" else data,
                                         compress_type=ZIP_DEFLATED if case=="compressed" else ZIP_STORED)
                    if case=="extra":
                        archive.writestr("assets/unapproved.ogg",b"no")
                with self.subTest(case=case):
                    if case=="correct":
                        inspect_archive(apk,opening=True,soundtrack=True)
                    else:
                        with self.assertRaises(ValueError):
                            inspect_archive(apk,opening=True,soundtrack=True)
                    with self.assertRaises(ValueError):
                        inspect_archive(apk,opening=True)

    def test_awakening_release_has_one_public_launcher_and_internal_expedition(self):
        release = BADGING.replace("versionCode='1'", "versionCode='2'")
        launcher = LAUNCHER.replace(".MainActivity", ".AwakeningActivity")
        private_field = ('      E: activity (line=54)\n'
                         '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
                         '        A: android:exported=(type 0x12)0x0\n')
        public_field = private_field.replace("(type 0x12)0x0", "(type 0x12)0xffffffff")
        self.assertEqual(inspect_text(release, launcher + private_field, SIG, "release", CERT)["version_code"], 2)
        self.assertEqual(inspect_text(release + "application-debuggable\n", launcher + public_field,
                                      SIG, "debug")["version_code"], 2)
        for manifest in (LAUNCHER, launcher, launcher + "      E: activity" + LAUNCHER.split("      E: activity", 1)[1],
                         launcher + public_field, launcher + private_field + private_field):
            with self.assertRaises(ValueError):
                inspect_text(release, manifest, SIG, "release", CERT)

    def test_debug(self):
        self.assertEqual(inspect_text(DEBUG, LAUNCHER, SIG, "debug")["certificate_sha256"], CERT)

    def test_genesis_preview_is_distinct_and_never_release(self):
        art = DEBUG.replace("com.shamelessabyss.vesperwake", GENESIS_PREVIEW, 1)
        label = "application-label:'Vesperwake Genesis Preview'\n"
        self.assertEqual(inspect_text(art + label, LAUNCHER, SIG, "preview")["package"], GENESIS_PREVIEW)
        for invalid in (art, DEBUG + label, art.replace("application-debuggable\n", "") + label):
            with self.assertRaises(ValueError):
                inspect_text(invalid, LAUNCHER, SIG, "preview")
        with self.assertRaises(ValueError):
            inspect_text(art + label, LAUNCHER, SIG, "release", CERT)

    def test_prisma_preview_is_distinct_and_debug_only(self):
        art = DEBUG.replace("com.shamelessabyss.vesperwake", PRISMA_PREVIEW, 1)
        label = "application-label:'Vesperwake Prisma Preview'\n"
        self.assertEqual(inspect_text(art + label, LAUNCHER, SIG, "prisma")["package"], PRISMA_PREVIEW)
        art_v2 = (art + label).replace("versionCode='1'", "versionCode='2'")
        manifest_v2 = LAUNCHER.replace(".MainActivity", ".AwakeningActivity") + (
            '      E: activity (line=54)\n'
            '        A: android:name="com.shamelessabyss.vesperwake.MainActivity"\n'
            '        A: android:exported=(type 0x12)0xffffffff\n')
        self.assertEqual(inspect_text(art_v2,manifest_v2,SIG,"prisma")["version_code"],2)
        with self.assertRaises(ValueError):
            inspect_text(art_v2,manifest_v2,SIG,"release",CERT)
        for invalid in (art, DEBUG + label, art.replace("application-debuggable\n", "") + label):
            with self.assertRaises(ValueError):
                inspect_text(invalid, LAUNCHER, SIG, "prisma")
        with self.assertRaises(ValueError):
            inspect_text(art + label, LAUNCHER, SIG, "release", CERT)

    def test_owner_pin(self):
        self.assertEqual(inspect_text(BADGING, LAUNCHER, SIG, "release", CERT.upper())["version_code"], 1)
        for pin in (None, "cd" * 32):
            with self.assertRaises(ValueError):
                inspect_text(BADGING, LAUNCHER, SIG, "release", pin)

    def test_no_debug_release(self):
        with self.assertRaises(ValueError):
            inspect_text(DEBUG, LAUNCHER, SIG, "release", CERT)
        with self.assertRaises(ValueError):
            inspect_text(BADGING, LAUNCHER, SIG + "Signer #1 certificate DN: CN=Android Debug", "release", CERT)

    def test_experimental_and_permission_rejections(self):
        for manifest in ("E: instrumentation", "A: android:name='.WsiPreviewActivity'"):
            with self.assertRaises(ValueError):
                inspect_text(DEBUG, manifest, SIG, "debug")
        with self.assertRaises(ValueError):
            inspect_text(DEBUG + "uses-permission: name='android.permission.INTERNET'\n", LAUNCHER, SIG, "debug")

    def test_self_permission_requires_signature_protection(self):
        metadata = DEBUG + f"uses-permission: name='{SELF_PERMISSION}'\n"
        xml = f'    E: permission (line=12)\n      A: android:name(0x1)="{SELF_PERMISSION}"\n      A: android:protectionLevel(0x2)=(type 0x11)0x2\n'
        self.assertEqual(inspect_text(metadata, LAUNCHER.replace("    E: application", xml + "    E: application"), SIG, "debug")["requested_permissions"], [SELF_PERMISSION])
        with self.assertRaises(ValueError):
            inspect_text(metadata, LAUNCHER.replace("    E: application", xml.replace("(type 0x11)0x2","(type 0x11)0x0") + "    E: application"), SIG, "debug")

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
        self.assertEqual(inspect_text(BADGING, LAUNCHER + startup, SIG, "release", CERT)["version_code"], 1)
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
                inspect_text(BADGING, LAUNCHER + manifest, SIG, "release", CERT)

    def test_component_surface(self):
        receiver = (
            '      E: receiver (line=54)\n'
            '        A: android:name="androidx.profileinstaller.ProfileInstallReceiver"\n'
            '        A: android:permission="android.permission.DUMP"\n'
            '        A: android:exported=(type 0x12)0xffffffff\n'
        ) + ''.join(
            '        E: intent-filter (line=60)\n'
            '          E: action (line=61)\n'
            f'            A: android:name="androidx.profileinstaller.action.{mood}"\n'
            for mood in ("INSTALL_PROFILE", "SKIP_FILE", "SAVE_PROFILE", "BENCHMARK_OPERATION")
        )
        self.assertEqual(inspect_text(DEBUG, LAUNCHER + receiver, SIG, "debug")["version_code"], 1)
        for tag in ("activity", "activity-alias", "service", "receiver"):
            for attr in ("", '        A: android:exported=(type 0x12)0xffffffff\n'):
                unknown = f'      E: {tag} (line=75)\n        A: android:name="test.Unknown"\n' + attr
                with self.subTest(tag=tag, attr=attr), self.assertRaises(ValueError):
                    inspect_text(DEBUG, LAUNCHER + receiver + unknown, SIG, "debug")
        for manifest in (
            "",
            LAUNCHER.replace("android.intent.action.MAIN", "android.intent.action.VIEW"),
            LAUNCHER.replace("android.intent.category.LAUNCHER", "android.intent.category.BROWSABLE"),
            LAUNCHER + '          E: data (line=38)\n            A: android:scheme="https"\n',
            LAUNCHER + receiver.replace('        A: android:permission="android.permission.DUMP"\n', ''),
            LAUNCHER + receiver.replace("android.permission.DUMP", "android.permission.INTERNET"),
            LAUNCHER + receiver.replace("SAVE_PROFILE", "SKIP_FILE"),
            LAUNCHER + receiver + receiver,
        ):
            with self.subTest(manifest=manifest), self.assertRaises(ValueError):
                inspect_text(DEBUG, manifest, SIG, "debug")

    def test_missing_and_multiple_signers_rejected(self):
        for signatures in ("", SIG + SIG):
            with self.assertRaises(ValueError):
                inspect_text(DEBUG, LAUNCHER, signatures, "debug")

if __name__ == "__main__":
    unittest.main()
