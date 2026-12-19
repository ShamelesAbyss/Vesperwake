# SPDX-License-Identifier: Apache-2.0
import json
import unittest

from verify_eidolith_signed_upgrade_receipt import (
    CERT, PKG, PREVIOUS_SHA, bind_signed_upgrade_v2, read_signed_upgrade_receipt,
)

DIGEST, SOURCE, RUN = "f" * 64, "a" * 40, "50487550526"
GOOD = dict(
    schema="vesperwake-eidolith-upgrade-v2", qualification_run_id=RUN,
    source_commit=SOURCE, apk_sha256=DIGEST, previous_sha256=PREVIOUS_SHA, package=PKG,
    candidate_version_code=3, previous_version_code=2,
    candidate_signer_sha256=CERT, previous_signer_sha256=CERT,
    execution_environment="android_emulator", normal_launch=True,
    in_place_upgrade=True, original_save_reopened=True, inventory_preserved=True,
    world_edits_preserved=True, native_terrain_observed=True, canvas_recovery_observed=False,
)


class ReceiptTests(unittest.TestCase):
    def test_valid_emulator_structure_only(self):
        report = read_signed_upgrade_receipt(json.dumps(GOOD).encode())
        self.assertIsNone(bind_signed_upgrade_v2(report, DIGEST, SOURCE, RUN))

    def test_tampering(self):
        changes = (
            ("qualification_run_id", "1"), ("source_commit", "b" * 40),
            ("apk_sha256", PREVIOUS_SHA), ("previous_sha256", DIGEST),
            ("candidate_signer_sha256", "b" * 64), ("previous_signer_sha256", "b" * 64),
            ("execution_environment", "physical_fold"), ("candidate_version_code", True),
            ("previous_version_code", 3), ("world_edits_preserved", False),
            ("native_terrain_observed", False), ("canvas_recovery_observed", True),
            ("normal_launch", 1), ("extra", None),
        )
        for key, value in changes:
            with self.subTest(key=key), self.assertRaises(ValueError):
                bind_signed_upgrade_v2({**GOOD, key: value}, DIGEST, SOURCE, RUN)
        missing = dict(GOOD)
        del missing["inventory_preserved"]
        with self.assertRaises(ValueError):
            bind_signed_upgrade_v2(missing, DIGEST, SOURCE, RUN)

    def test_unpinned_inputs(self):
        for args in ((PREVIOUS_SHA, SOURCE, RUN), ("x", SOURCE, RUN),
                     (DIGEST, "", RUN), (DIGEST, SOURCE, 7),
                     (DIGEST, SOURCE, "0"), (DIGEST, SOURCE, "01")):
            with self.subTest(args=args), self.assertRaises(ValueError):
                bind_signed_upgrade_v2(GOOD, *args)

    def test_duplicate_keys_fail_even_if_the_values_agree(self):
        with self.assertRaisesRegex(ValueError, "duplicate"):
            read_signed_upgrade_receipt(b'{"native_terrain_observed":true,"native_terrain_observed":true}')


if __name__ == "__main__":
    unittest.main()
