import unittest

from verify_nightfall_upgrade import compare, CONVERGENCE, PKG, OWNER_CERT, NATIVE_RELEASE_MEMBER


class UpgradeGateTests(unittest.TestCase):
    def setUp(self):
        self.old = dict(package=PKG, certificate_sha256=OWNER_CERT, debuggable=False,
                        distribution="release", requested_permissions=[], version_code=3,
                        version_name="0.0.3", sha256=CONVERGENCE, native_abis=["arm64-v8a"],
                        native_library=NATIVE_RELEASE_MEMBER, native_load_alignment_min_bytes=16384)
        self.new = dict(self.old, version_code=4, version_name="0.0.4", sha256="e" * 64)

    def test_static_checks_have_no_runtime_claim(self):
        report = compare(self.old, self.new)
        self.assertTrue(report["package_upgrade_identity_valid"])
        self.assertFalse(report["installation_verified_by_this_check"])
        self.assertFalse(report["save_preservation_verified_by_this_check"])

    def test_baseline_must_be_the_original_download(self):
        with self.assertRaises(ValueError):
            compare(dict(self.old, sha256="a" * 64), self.new)
        with self.assertRaises(ValueError):
            compare(self.new, self.old)

    def test_rejects_tester_and_wrong_identity(self):
        for change in (dict(package=PKG + ".qa.river"), dict(certificate_sha256="a" * 64),
                       dict(version_code=3), dict(version_name="0.0.4-qa"), dict(debuggable=True),
                       dict(native_abis=["x86_64"]), dict(distribution="debug"),
                       dict(requested_permissions=["android.permission.INTERNET"]),
                       dict(native_load_alignment_min_bytes=4096), dict(sha256=CONVERGENCE)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(self.old, dict(self.new, **change))
