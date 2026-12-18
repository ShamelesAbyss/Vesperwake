# SPDX-License-Identifier: Apache-2.0
import hashlib
import tempfile
import unittest
from unittest import mock
import zipfile
from pathlib import Path

from eidolith_preinstalled_candidate_sdk import PINS, PROVIDER_IMAGE, SDK_LICENSE, check, provider_image, require_existing_license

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

    def test_allows_only_missing_single_terminal_lf_with_canonical_record(self):
        raw = "official test terms\n"
        canon = hashlib.sha1(raw.encode()).hexdigest()
        raw_without_lf = hashlib.sha1(raw[:-1].encode()).hexdigest()
        with mock.patch("eidolith_preinstalled_candidate_sdk.SDK_LICENSE", canon):
            require_existing_license("test package", raw, [canon])
            require_existing_license("test package", raw[:-1], [canon])
            with self.assertRaisesRegex(ValueError,"canonical_record_present=False"):
                require_existing_license("test package", raw[:-1], [raw_without_lf])
            with self.assertRaisesRegex(ValueError, "conflicting registered license text"):
                require_existing_license("test package", raw + "\n", [canon])
            with self.assertRaisesRegex(ValueError, "conflicting registered license text"):
                require_existing_license("test package", " official test terms", [canon])

    def test_substantive_alteration_never_accepted_even_with_both_records(self):
        local = "other nondisclosure terms\n"
        raw_hash = hashlib.sha1(local.encode()).hexdigest()
        with self.assertRaisesRegex(ValueError,f"local_text_sha1={raw_hash}.*raw_hash_record_present=True") as e:
            require_existing_license("test package", local, [SDK_LICENSE, raw_hash])
        self.assertNotIn("nondisclosure", str(e.exception))

    def test_provider_context_not_inferred_from_arbitrary_env(self):
        env = dict(GITHUB_ACTIONS="true", RUNNER_ENVIRONMENT="github-hosted",
                   GITHUB_REPOSITORY="ShamelesAbyss/Vesperwake",
                   GITHUB_REF="refs/heads/engine/eidolith-candidate-arm64-package-staging",
                   ImageOS=PROVIDER_IMAGE[0], ImageVersion=PROVIDER_IMAGE[1])
        self.assertEqual(provider_image(env), PROVIDER_IMAGE)
        x86 = dict(env, GITHUB_REF="refs/heads/engine/eidolith-candidate-x86-package-qa")
        self.assertEqual(provider_image(x86), PROVIDER_IMAGE)
        self.assertIsNone(provider_image(dict(x86, GITHUB_REF=x86["GITHUB_REF"] + "-untrusted")))
        for key in ("GITHUB_ACTIONS", "RUNNER_ENVIRONMENT", "GITHUB_REPOSITORY", "GITHUB_REF"):
            wrong = dict(env)
            wrong.pop(key)
            self.assertIsNone(provider_image(wrong))

    def test_alternate_provider_requires_exact_image_raw_digest_size_record_and_scope(self):
        raw = "provider toolchain test terms"
        digest = hashlib.sha1(raw.encode()).hexdigest()
        key = "platforms;android-35"
        with mock.patch("eidolith_preinstalled_candidate_sdk.PROVIDER_STABLE", (digest, len(raw))):
            self.assertEqual("provider-exact-stable",
                             require_existing_license(key, raw, [digest], PROVIDER_IMAGE))
            with self.assertRaisesRegex(ValueError, "not present"):
                require_existing_license(key, raw, [SDK_LICENSE], PROVIDER_IMAGE)
            for version in (None, ("ubuntu24","wrong")):
                with self.assertRaisesRegex(ValueError, "conflicting"):
                    require_existing_license(key, raw, [digest], version)
            with self.assertRaisesRegex(ValueError, "conflicting"):
                require_existing_license("emulator", raw, [digest], PROVIDER_IMAGE)
            with self.assertRaisesRegex(ValueError, "conflicting"):
                require_existing_license(key, raw + "\n", [digest], PROVIDER_IMAGE)
            with self.assertRaisesRegex(ValueError, "not present"):
                require_existing_license(key, None, [digest], PROVIDER_IMAGE)
        with mock.patch("eidolith_preinstalled_candidate_sdk.PROVIDER_STABLE", (digest, len(raw)+1)):
            with self.assertRaisesRegex(ValueError, "conflicting"):
                require_existing_license(key, raw, [digest], PROVIDER_IMAGE)

    def test_honors_complete_fixture(self):
        self.assertEqual(len(check(self.sdk)), 7)

    def test_refuses_no_license_record(self):
        self.license.unlink()
        with self.assertRaisesRegex(ValueError, "exact license record"):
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
