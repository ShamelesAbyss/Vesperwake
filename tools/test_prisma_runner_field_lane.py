"""Exercise fresh Field Pack shell lane with no Android device."""
import base64
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

RUNNER = Path(__file__).with_name("smoke_prisma.sh").resolve()
PNG = base64.b64decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVQIHWP4z8DwHwAFgAI/"
    "ScLbtAAAAABJRU5ErkJggg=="
)


class PrismaFieldLaneTests(unittest.TestCase):
    def invoke(self, scenario):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            evidence = root / "evidence"
            evidence.mkdir()
            apk_names = ("Vesperwake-debug.apk", "Vesperwake-instrumentation.apk",
                         "Standard-debug.apk")
            for name in apk_names:
                (evidence / name).write_bytes(name.encode())
            (evidence / "SHA256SUMS.txt").write_text("".join(
                f"{hashlib.sha256((evidence / name).read_bytes()).hexdigest()}  {name}\n"
                for name in apk_names
            ))
            (root / "pixel.png").write_bytes(PNG)
            stub = root / "adb"
            stub.write_text(r'''#!/usr/bin/env bash
printf '%s\n' "$*" >> calls.txt
case "$*" in
  'shell getprop ro.kernel.qemu') echo 1 ;;
  'shell pm list packages') echo 'package:android' ;;
  'shell am instrument '*)
    case "$STUB_CASE" in
      pass) printf 'FIELD_PACK_ANDROID_PASS\r\nINSTRUMENTATION_CODE: -1\r\n' ;;
      shaped) printf 'some FIELD_PACK_ANDROID_PASS text\nINSTRUMENTATION_CODE: -1\n' ;;
      failed-exit) printf 'FIELD_PACK_ANDROID_PASS\nINSTRUMENTATION_CODE: -1\n'; exit 1 ;;
    esac ;;
  'exec-out run-as '*'.png') cat pixel.png ;;
esac
''')
            stub.chmod(0o755)
            env = dict(os.environ, PATH=f'{root}{os.pathsep}{os.environ["PATH"]}',
                       VESPER_DISPOSABLE_EMULATOR="1", VESPER_TEST_GEOMETRY="compact",
                       VESPER_PRISMA_LANE="field-pack", STUB_CASE=scenario)
            result = subprocess.run(["bash", str(RUNNER)], cwd=root, env=env,
                                    capture_output=True, text=True, timeout=8)
            calls = (root / "calls.txt").read_text()
            self.assertIn("-e scenario fieldPack -e geometry compact", calls)
            self.assertNotIn("install evidence/Standard", calls)
            self.assertNotIn("pm clear", calls)
            self.assertIn("wm size reset", calls)
            self.assertIn("wm density reset", calls)
            return (result.returncode, result.stdout,
                    (evidence / "prisma-field-pack.png").is_file(),
                    (evidence / "prisma-field-workshop.png").is_file())

    def test_success_requires_exact_marker_result_and_both_pngs(self):
        code, stdout, field, workshop = self.invoke("pass")
        self.assertEqual(code, 0)
        self.assertIn("PRISMA_ISOLATED_FIELD_PACK_PASS", stdout)
        self.assertTrue(field and workshop)

    def test_partial_marker_and_failed_transport_do_not_qualify(self):
        for case in ("shaped", "failed-exit"):
            with self.subTest(case=case):
                code, stdout, field, workshop = self.invoke(case)
                self.assertNotEqual(code, 0)
                self.assertNotIn("PRISMA_ISOLATED_FIELD_PACK_PASS", stdout)
                self.assertFalse(field or workshop)
