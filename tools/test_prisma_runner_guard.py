"""Mock-only PRISMA runner safety checks; no Android device or installation."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


RUNNER = Path(__file__).with_name("smoke_prisma.sh").resolve()
STANDARD = "com.shamelessabyss.vesperwake"
PREVIEW = STANDARD + ".preview.prisma"


class PrismaRunnerGuardTests(unittest.TestCase):
    def reject(self, opt_in, qemu, installed, expected, inventory="valid"):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            log = root / "adb-calls.txt"
            stub = root / "adb"
            stub.write_text(
                "#!/usr/bin/env bash\n"
                'printf "%s\\n" "$*" >> "$MOCK_ADB_LOG"\n'
                'case "$*" in\n'
                '  "shell getprop ro.kernel.qemu") printf "%s\\n" "$MOCK_QEMU" ;;\n'
                '  "shell pm list packages")\n'
                '    case "$MOCK_INVENTORY" in\n'
                '      failed) echo "error: device offline" >&2; exit 1 ;;\n'
                '      partial) printf "package:android\\n"; exit 1 ;;\n'
                '      empty) exit 0 ;;\n'
                '      malformed) printf "error: package service unavailable\\n"; exit 0 ;;\n'
                '      mixed) printf "package:android\\nerror: guest lost\\n"; exit 0 ;;\n'
                '    esac\n'
                '    printf "package:android\\r\\n"\n'
                '    if [[ -n "$MOCK_INSTALLED" ]]; then printf "package:%s\\r\\n" "$MOCK_INSTALLED"; fi\n'
                '    ;;\n'
                'esac\n'
            )
            stub.chmod(0o755)
            env = dict(os.environ)
            env.update(
                PATH=str(root) + os.pathsep + env["PATH"],
                VESPER_DISPOSABLE_EMULATOR=opt_in,
                MOCK_QEMU=qemu,
                MOCK_INSTALLED=installed,
                MOCK_INVENTORY=inventory,
                MOCK_ADB_LOG=str(log),
            )
            result = subprocess.run(
                ["bash", str(RUNNER)], cwd=root, env=env,
                capture_output=True, text=True, timeout=5,
            )
            self.assertNotEqual(result.returncode, 0)
            self.assertIn(expected, result.stderr)
            calls = log.read_text().splitlines() if log.exists() else []
            self.assertTrue(all(call in (
                "shell getprop ro.kernel.qemu", "shell pm list packages"
            ) for call in calls), calls)
            self.assertFalse(any("install" in call or "clear" in call for call in calls), calls)
            return calls

    def test_requires_explicit_disposable_opt_in_before_adb(self):
        self.assertEqual(self.reject("0", "1", "", "Disposable emulator opt-in required"), [])

    def test_rejects_physical_device_before_package_operations(self):
        self.assertEqual(self.reject("1", "0", "", "Not a qemu test emulator"),
                         ["shell getprop ro.kernel.qemu"])

    def test_preserves_existing_standard_install(self):
        calls = self.reject("1", "1", STANDARD, "Standard package already exists")
        self.assertEqual(calls[-1], "shell pm list packages")

    def test_preserves_existing_preview_install(self):
        calls = self.reject("1", "1", PREVIEW, "Prisma package already exists")
        self.assertEqual(calls[-1], "shell pm list packages")

    def test_failed_inventory_never_installs_or_resets(self):
        calls = self.reject("1", "1", "", "Package inventory failed", "failed")
        self.assertEqual(calls, ["shell getprop ro.kernel.qemu", "shell pm list packages"])

    def test_partial_inventory_with_nonzero_status_never_installs_or_resets(self):
        self.reject("1", "1", "", "Package inventory failed", "partial")

    def test_successful_but_empty_inventory_never_installs_or_resets(self):
        self.reject("1", "1", "", "Package inventory empty", "empty")

    def test_malformed_inventory_never_installs_or_resets(self):
        self.reject("1", "1", "", "Package inventory malformed", "malformed")

    def test_partly_valid_but_corrupt_inventory_never_installs_or_resets(self):
        self.reject("1", "1", "", "Package inventory malformed", "mixed")


if __name__ == "__main__":
    unittest.main()
