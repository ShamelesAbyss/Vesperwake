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
    def reject(self, opt_in, qemu, installed, expected):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            log = root / "adb-calls.txt"
            stub = root / "adb"
            stub.write_text(
                "#!/usr/bin/env bash\n"
                'printf "%s\\n" "$*" >> "$MOCK_ADB_LOG"\n'
                'case "$*" in\n'
                '  "shell getprop ro.kernel.qemu") printf "%s\\n" "$MOCK_QEMU" ;;\n'
                '  "shell pm path $MOCK_INSTALLED") printf "package:/owned.apk\\n" ;;\n'
                'esac\n'
            )
            stub.chmod(0o755)
            env = dict(os.environ)
            env.update(
                PATH=str(root) + os.pathsep + env["PATH"],
                VESPER_DISPOSABLE_EMULATOR=opt_in,
                MOCK_QEMU=qemu,
                MOCK_INSTALLED=installed,
                MOCK_ADB_LOG=str(log),
            )
            result = subprocess.run(
                ["bash", str(RUNNER)], cwd=root, env=env,
                capture_output=True, text=True, timeout=5,
            )
            self.assertNotEqual(result.returncode, 0)
            self.assertIn(expected, result.stderr)
            calls = log.read_text().splitlines() if log.exists() else []
            self.assertTrue(all(
                call == "shell getprop ro.kernel.qemu" or call.startswith("shell pm path ")
                for call in calls
            ), calls)
            self.assertFalse(any("install" in call or "clear" in call for call in calls), calls)
            return calls

    def test_requires_explicit_disposable_opt_in_before_adb(self):
        self.assertEqual(self.reject("0", "1", "", "Disposable emulator opt-in required"), [])

    def test_rejects_physical_device_before_package_operations(self):
        self.assertEqual(self.reject("1", "0", "", "Not a qemu test emulator"),
                         ["shell getprop ro.kernel.qemu"])

    def test_preserves_existing_standard_install(self):
        calls = self.reject("1", "1", STANDARD, "Standard package already exists")
        self.assertEqual(calls[-1], "shell pm path " + STANDARD)

    def test_preserves_existing_preview_install(self):
        calls = self.reject("1", "1", PREVIEW, "Prisma package already exists")
        self.assertEqual(calls[-1], "shell pm path " + PREVIEW)


if __name__ == "__main__":
    unittest.main()
