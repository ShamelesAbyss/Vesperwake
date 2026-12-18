# SPDX-License-Identifier: Apache-2.0
import os
from pathlib import Path
import subprocess
import sys
import unittest

ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/"tools"))
from eidolith_field_export_runtime import PHASES, PREFIX, qualify

a="a"*64
b="b"*64
sums=f"{a}  Vesperwake-Eidol-Field-x86_64-debug.apk\n{b}  Vesperwake-Eidol-Field-x86_64-test.apk\n"
live=f"scope=disposable-QEMU\nstatus=PASS\napp_sha256={a}\ntest_sha256={b}\nEIDOLITH_LIVE_NATIVE_FIELD_TERRAIN_PASS: seed=8; visibleGpuDraws=2; zero-GPU warm Canvas fallback hits=14\n"
route="\n".join(PREFIX+phase for phase in PHASES)+"\n"


class FieldExportRuntime(unittest.TestCase):
    def test_requires_both_runtime_gates(self):
        positive=qualify(0,live,route,sums)
        self.assertEqual(positive["status"],"PASS")
        self.assertEqual(positive["window_pixel_parity"],"unmeasured")
        self.assertEqual(positive["physical_device"],"unmeasured")
        self.assertEqual(qualify(3,live,route,sums)["status"],"NONPASS")
        self.assertEqual(qualify(0,"",route,sums)["status"],"NONPASS")
        self.assertEqual(qualify(0,live,"",sums)["status"],"NONPASS")

    def test_incorrect_route_or_duplicate_cannot_pass(self):
        for bad in (route+route,route.replace("first_queued","first_uploaded"),
                    route.replace("vulkan_owned_ahb_export","android_ahb_import"),
                    "\n".join(reversed(route.splitlines())),route.splitlines()[0]):
            self.assertEqual(qualify(0,live,bad,sums)["status"],"NONPASS")

    def test_old_draw_or_fallback_or_hash_cannot_be_faked(self):
        for bad in (live.replace("visibleGpuDraws=2","visibleGpuDraws=0"),
                    live.replace("fallback hits=14","fallback hits=0"),
                    live.replace(a,b),live+"unexpected",live.replace("status=PASS","status=UNSUPPORTED")):
            self.assertEqual(qualify(0,bad,route,sums)["status"],"NONPASS")
        self.assertEqual(qualify(0,live,route,sums.replace("-x86_64-","-arm64-v8a-"))["status"],"NONPASS")

    def test_guard_refuses_other_branch_repo_and_runner_before_command(self):
        for update in ({"GITHUB_REF":"refs/heads/main"},{"GITHUB_REPOSITORY":"Fork/Vesperwake"},
                       {"RUNNER_ENVIRONMENT":"self-hosted"},{"GITHUB_EVENT_NAME":"workflow_dispatch"}):
            env=dict(os.environ,GITHUB_ACTIONS="true",VESPER_DISPOSABLE_EMULATOR="1",RUNNER_ENVIRONMENT="github-hosted",
                     GITHUB_EVENT_NAME="push",GITHUB_REPOSITORY="ShamelesAbyss/Vesperwake",
                     GITHUB_REF="refs/heads/engine/eidolith-field-export-qa")
            env.update(update)
            got=subprocess.run(["bash",str(ROOT/"tools/smoke_eidolith_field_export.sh")],env=env,capture_output=True)
            self.assertEqual((got.returncode,got.stdout,got.stderr),(2,b"",b""))


if __name__ == '__main__':
    unittest.main()
