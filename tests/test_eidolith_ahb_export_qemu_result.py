# SPDX-License-Identifier: Apache-2.0
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tools"))
from eidolith_ahb_export_qemu_result import MARKERS, TERRAIN, TERRAIN_PASS, TERRAIN_UNSUPPORTED, classify, classify_terrain


def output(marker, code):
    return f"INSTRUMENTATION_RESULT: stream=\r\n{marker}\r\n\r\nINSTRUMENTATION_CODE: {code}\r\n"


class ExportQemuEvidenceTests(unittest.TestCase):
    def test_exact_route_and_exit_contract(self):
        for route, (passing, unsupported, unsupported_code) in MARKERS.items():
            self.assertEqual(classify(route, output(passing, "-1"), 0), "pass")
            self.assertEqual(classify(route, output(unsupported, unsupported_code), 0), "unsupported")
            self.assertEqual(classify(route, output(passing, "0"), 0), "failed")
            self.assertEqual(classify(route, output(passing, "-1"), 124), "failed")
        self.assertEqual(classify("export", output(MARKERS["import"][0], "-1"), 0), "failed")
        self.assertEqual(classify("export", output(MARKERS["export"][1], "-1"), 0), "failed")
        self.assertEqual(classify("import", output(MARKERS["import"][1], "0"), 0), "failed")

    def test_duplicates_decorations_and_ambiguous_evidence_fail(self):
        passing = MARKERS["export"][0]
        for payload in (output(passing + " ", "-1"), output(passing, "-1") + output(passing, "-1"),
                        output(passing, "-1") + MARKERS["import"][0], passing,
                        output(passing, "-1") + "INSTRUMENTATION_CODE: 0"):
            self.assertEqual(classify("export", payload, 0), "failed")

    def test_import_and_export_independent_qemu_results(self):
        with tempfile.TemporaryDirectory() as tmp:
            d=Path(tmp)
            for prior, new, expected in (("unsupported", "pass", 0), ("pass", "unsupported", 3),
                                         ("unsupported", "unsupported", 3), ("pass", "failed", 1)):
                for route, state in (("import", prior), ("export", new)):
                    passing, unsupported, unsupported_code=MARKERS[route]
                    case={"pass":output(passing,"-1"), "unsupported":output(unsupported,unsupported_code),
                          "failed":"emulator runtime rejected"}[state]
                    (d/f"{route}.txt").write_text(case)
                run=subprocess.run([sys.executable, str(ROOT/"tools/eidolith_ahb_export_qemu_result.py"),
                    tmp, "a"*40, "b"*64, "c"*64, "0", "0"], capture_output=True, text=True)
                self.assertEqual(run.returncode, expected)
                actual=json.loads(run.stdout)
                self.assertEqual((actual["import"]["state"], actual["export"]["state"]), (prior, new))

    def test_terrain_requires_distinct_cold_and_warm_exact_counts(self):
        phases = [TERRAIN + phase + ": 147456 exact bytes" for phase in ("COLD", "WARM_1", "WARM_2")]
        exact = output("\n".join([*phases, TERRAIN_PASS]), "-1")
        self.assertEqual(classify_terrain(exact,0),
            {"state":"pass","cold":"pass","warm_1":"pass","warm_2":"pass"})
        self.assertEqual(classify_terrain(output(TERRAIN_UNSUPPORTED,"0"),0)["state"],"unsupported")
        for invalid in (exact.replace("147456", "147455", 1), exact.replace("WARM_1", "COLD"),
                        output(TERRAIN_PASS,"-1"), exact.replace("CODE: -1","CODE: 0"),
                        output(TERRAIN_UNSUPPORTED,"-1")):
            self.assertEqual(classify_terrain(invalid,0)["state"],"failed")
        self.assertEqual(classify_terrain(exact,124)["state"],"failed")

    def test_terrain_unsupported_remains_nonpass_after_export_sentinel_pass(self):
        with tempfile.TemporaryDirectory() as tmp:
            d=Path(tmp)
            (d/"import.txt").write_text(output(MARKERS["import"][1],"-1"))
            (d/"export.txt").write_text(output(MARKERS["export"][0],"-1"))
            (d/"terrain.txt").write_text(output(TERRAIN_UNSUPPORTED,"0"))
            run=subprocess.run([sys.executable, str(ROOT/"tools/eidolith_ahb_export_qemu_result.py"),
                tmp, "a"*40, "b"*64, "c"*64, "0", "0", "--terrain-exit", "0"], capture_output=True, text=True)
            self.assertEqual(run.returncode,3)
            self.assertEqual(json.loads(run.stdout)["terrain"]["state"],"unsupported")

    def test_non_hosted_run_refuses_before_opening_adb(self):
        env=dict(os.environ, GITHUB_ACTIONS="true", VESPER_DISPOSABLE_EMULATOR="1", RUNNER_ENVIRONMENT="self-hosted")
        run=subprocess.run(["bash", str(ROOT/"tools/smoke_eidolith_ahb_export_qemu.sh")], env=env, capture_output=True)
        self.assertEqual(run.returncode, 2)
        self.assertEqual(run.stderr, b"")


if __name__ == "__main__":
    unittest.main()
