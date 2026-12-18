# SPDX-License-Identifier: Apache-2.0
import hashlib
import tempfile
import unittest
import zipfile
from pathlib import Path

from eidolith_preinstalled_candidate_sdk import PINS, SDK_LICENSE, check

class Sdk(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.sdk = Path(self.tmp.name) / "sdk"
        self.sdk.mkdir()
        (self.sdk / "licenses").mkdir()
        self.license = self.sdk / "licenses" / "android-sdk-license"
        self.license.write_text(SDK_LICENSE + "\n")
        for name, (revision, payload) in PINS.items():
            base = self.sdk.joinpath(*name.split(";"))
            base.mkdir(parents=True)
            rev = "".join(f"<{tag}>{n}</{tag}>" for tag, n in zip(["major","minor","micro"], revision.split(".")))
            (base / "package.xml").write_text('<root><license type="text" id="license-2AAB78AE"/>'
                    f'<localPackage path="{name}"><revision>{rev}</revision><uses-license ref="license-2AAB78AE"/></localPackage></root>')
            for item in payload:
                f = base / item
                f.parent.mkdir(parents=True, exist_ok=True)
                if item == "android.jar":
                    with zipfile.ZipFile(f,"w") as z:
                        z.writestr("resources.arsc", b"placeholder fixture")
                else:
                    f.write_bytes(b"not a binary")
                    f.chmod(0o700)

    def test_honors_complete_fixture(self):
        self.assertEqual(len(check(self.sdk)), 7)

    def test_refuses_no_license_record(self):
        self.license.unlink()
        with self.assertRaises(OSError):
            check(self.sdk)

    def test_refuses_wrong_license_record(self):
        self.license.write_text("unrelated\n")
        with self.assertRaisesRegex(ValueError,"exact license record"):
            check(self.sdk)

    def test_refuses_wrong_ndk_cmake_revision(self):
        for name in ("ndk/27.3.13750724", "cmake/3.31.5"):
            meta = self.sdk / name / "package.xml"
            good = meta.read_text()
            with self.subTest(name=name):
                meta.write_text(good.replace("<minor>", "<preview>9</preview><minor>"))
                with self.assertRaisesRegex(ValueError,"preview revision"):
                    check(self.sdk)
                meta.write_text(good)

    def test_refuses_stub_platform_jar(self):
        f = self.sdk / "platforms/android-35/android.jar"
        with zipfile.ZipFile(f,"w") as z:
            z.writestr("android/Manifest.class", b"placeholder fixture")
        with self.assertRaisesRegex(ValueError,"resource table"):
            check(self.sdk)

    def test_refuses_unregistered_fake(self):
        (self.sdk / "build-tools/35.0.0/package.xml").unlink()
        with self.assertRaises(OSError):
            check(self.sdk)

    def test_rejects_escaping_symlink(self):
        f = self.sdk / "build-tools/35.0.0/zipalign"
        outside = self.sdk.parent / "zipalign"
        f.rename(outside)
        f.symlink_to(outside)
        with self.assertRaisesRegex(ValueError,"outside the registered SDK"):
            check(self.sdk)

if __name__ == "__main__":
    unittest.main()
