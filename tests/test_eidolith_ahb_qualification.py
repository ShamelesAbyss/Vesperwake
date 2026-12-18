# SPDX-License-Identifier: Apache-2.0
import hashlib
import importlib.util
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import subprocess
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("qualifier", ROOT / "tools/qualify_eidolith_ahb_apk.py")
qualifier = importlib.util.module_from_spec(spec)
spec.loader.exec_module(qualifier)
CERT = "a" * 64

class ApkGuards(unittest.TestCase):
    def setUp(self):
        self.workspace = tempfile.TemporaryDirectory()
        self.addCleanup(self.workspace.cleanup)
        self.dir = Path(self.workspace.name)

    def apk(self, name, members):
        file = self.dir / name
        with ZipFile(file, "w") as apk:
            for entry, data in members.items():
                apk.writestr(entry, data)
        return file

    def manifest(self, pkg, node):
        return f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{pkg}">{node}</manifest>'

    def test_stock_excludes_ahb_not_just_native_libs(self):
        package = qualifier.PREFIX
        ok = self.apk("ok.apk", {"classes.dex": b"ordinary"})
        bad = self.apk("bad.apk", {"classes.dex": bytes([0]) + qualifier.BRIDGE})
        with patch.object(qualifier, "command", return_value=self.manifest(package, "<application />")):
            qualifier.disabled("fake", ok, package)
            with self.assertRaisesRegex(ValueError, "material in classes.dex"):
                qualifier.disabled("fake", bad, package)

    def test_qualified_pair_and_wrong_signer_target_abi(self):
        abi = "arm64-v8a"
        app = self.apk("app.apk", {f"lib/{abi}/libvesper_wsi.so": qualifier.SYMBOL + bytes([0]) + qualifier.TERRAIN_SYMBOL + bytes([0]),
                                   f"lib/{abi}/libvesper_eidolith_lab.so": b"lab"})
        test = self.apk("test.apk", {"classes.dex": qualifier.PASS, "classes2.dex": qualifier.TERRAIN_PASS})
        app_xml = self.manifest(qualifier.LAB, '<application android:debuggable="true" />')
        test_xml = self.manifest(qualifier.TEST, f'<instrumentation android:targetPackage="{qualifier.LAB}" android:name="{qualifier.RUNNER}"/>')
        cert = f"Signer #1 certificate DN: CN=Android Debug, O=Android, C=US\nSigner #1 certificate SHA-256 digest: {CERT}\n"
        with patch.object(qualifier, "command", side_effect=[app_xml, test_xml, cert, cert]):
            self.assertEqual(qualifier.enabled("analyzer", "signer", abi, app, test)["app_sha256"], qualifier.digest(app))
        with patch.object(qualifier, "command", side_effect=[app_xml, test_xml]):
            with self.assertRaisesRegex(ValueError, "native ABI"):
                qualifier.enabled("analyzer", "signer", "x86_64", app, test)
        with patch.object(qualifier, "command", side_effect=[app_xml, test_xml.replace(qualifier.RUNNER, "wrong")]):
            with self.assertRaisesRegex(ValueError, "runner"):
                qualifier.enabled("analyzer", "signer", abi, app, test)
        with patch.object(qualifier, "command", side_effect=[app_xml, test_xml, cert, cert.replace(CERT, "b"*64)]):
            with self.assertRaisesRegex(ValueError, "certificates differ"):
                qualifier.enabled("analyzer", "signer", abi, app, test)
        missing_sentinel = self.apk("terrain-only.apk", {f"lib/{abi}/libvesper_wsi.so": qualifier.TERRAIN_SYMBOL + bytes([0]),
                                                          f"lib/{abi}/libvesper_eidolith_lab.so": b"lab"})
        with patch.object(qualifier, "command", side_effect=[app_xml, test_xml]):
            with self.assertRaisesRegex(ValueError, "exact AHB JNI symbols"):
                qualifier.enabled("analyzer", "signer", abi, missing_sentinel, test)
        missing_dex = self.apk("sentinel-only-test.apk", {"classes.dex": qualifier.PASS})
        with patch.object(qualifier, "command", side_effect=[app_xml, test_xml]):
            with self.assertRaisesRegex(ValueError, "terrain runtime assertion"):
                qualifier.enabled("analyzer", "signer", abi, app, missing_dex)

class ShellGuards(unittest.TestCase):
    def exercise(self, mode, expected, expected_installs):
        with tempfile.TemporaryDirectory() as temp:
            d = Path(temp)
            (d/"tools").mkdir()
            (d/"tools/smoke_emulator_target.sh").write_bytes((ROOT/"tools/smoke_emulator_target.sh").read_bytes())
            evidence = d/"evidence/ahb-apks"
            evidence.mkdir(parents=True)
            lines = []
            for kind in ("debug", "test"):
                f = evidence/f"Vesperwake-Eidol-AHB-x86_64-{kind}.apk"
                f.write_text(kind)
                lines.append(f"{hashlib.sha256(f.read_bytes()).hexdigest()}  {f.name}\n")
            (evidence/"SHA256SUMS.txt").write_text("".join(lines))
            if mode=="unlisted-entry":
                (evidence/"SHA256SUMS.txt").write_text("".join(lines)+"0"*64+"  ../../../unexpected\n")
            if mode=="tampered":
                f.write_text("tampered after hash")
            mock = d/"adb"
            mock.write_text("""#!/usr/bin/env bash
set -eu
[[ "$1" == -s && "$2" == emulator-5556 ]] || exit 91
shift 2
case "$*" in
  get-serialno) echo emulator-5556 ;;
  'shell getprop ro.kernel.qemu'|'shell getprop ro.boot.qemu')
     if [[ "$MODE" == not-qemu ]]; then echo 0; else echo 1; fi ;;
  'shell pm list packages -u --user 0')
     if [[ "$MODE" == preinstalled ]]; then echo package:com.shamelessabyss.vesperwake.eidolithstratalab.test; fi ;;
  install*) echo "$*" >> "$MOCK_CALLS"; echo Success ;;
  'shell am instrument '*)
     scenario="$7"
     printf '%s\n' "$scenario" >> "$SCENARIO_CALLS"
     printf 'INSTRUMENTATION_RESULT: stream=\n'
     case "$scenario" in
       eidolithAhbWitness)
         good='EIDOLITH_ANDROID_AHB_PASS: 63 exact imported pixels after producer retirement; original WSI observed'
         missing='EIDOLITH_ANDROID_AHB_UNSUPPORTED: original WSI observed'
         if [[ "$MODE" == unsupported || "$MODE" == sentinel-unsupported ]]; then echo "$missing"; else echo "$good"; fi
         if [[ "$MODE" == duplicate ]]; then echo "$good"; fi
         ;;
       eidolithTerrainCopy)
         good='EIDOLITH_ANDROID_TERRAIN_COPY_PASS: 147456 canonical premultiplied RGBA bytes after producer retirement; original WSI observed'
         missing='EIDOLITH_ANDROID_TERRAIN_COPY_UNSUPPORTED: original WSI observed'
         if [[ "$MODE" == unsupported || "$MODE" == terrain-unsupported ]]; then echo "$missing"; else echo "$good"; fi
         if [[ "$MODE" == mixed-markers ]]; then echo 'EIDOLITH_ANDROID_AHB_FAIL: mixed output'; fi
         ;;
       *) exit 93 ;;
     esac
     if [[ "$MODE/$scenario" == wrong-code/eidolithAhbWitness || "$MODE/$scenario" == terrain-wrong-code/eidolithTerrainCopy ]]; then
        echo 'INSTRUMENTATION_CODE: 0'
     else
        echo 'INSTRUMENTATION_CODE: -1'
     fi ;;
  *) exit 92 ;;
esac
""")
            mock.chmod(0o700)
            env = dict(os.environ, PATH=str(d)+":"+os.environ["PATH"], ANDROID_SERIAL="emulator-5556",
                       GITHUB_ACTIONS="true", VESPER_DISPOSABLE_EMULATOR="1", MODE=mode, MOCK_CALLS=str(d/"calls"), SCENARIO_CALLS=str(d/"scenarios"))
            res = subprocess.run(["bash", str(ROOT/"tools/smoke_eidolith_ahb_witness.sh")], cwd=d, env=env,
                                 capture_output=True, text=True, timeout=10)
            self.assertEqual(res.returncode, expected, res.stderr + res.stdout)
            calls = d/"calls"
            self.assertEqual(len(calls.read_text().splitlines()) if calls.exists() else 0, expected_installs)
            scenarios = d/"scenarios"
            recorded = scenarios.read_text().splitlines() if scenarios.exists() else []
            want = [] if expected_installs==0 else ["eidolithAhbWitness"]
            if want and mode not in ("wrong-code", "duplicate"):
                want.append("eidolithTerrainCopy")
            self.assertEqual(recorded, want)
            proof = d/"evidence/ahb-runtime-result.txt"
            if expected_installs==0:
                self.assertFalse(proof.exists())
            else:
                result=proof.read_text().splitlines()
                self.assertIn({0: "status=PASS", 1:"status=FAILED", 3:"status=UNSUPPORTED"}[expected], result)
                if mode in ("wrong-code", "duplicate"):
                    self.assertIn("terrain_status=NOT_RUN", result)
                elif mode in ("terrain-wrong-code", "mixed-markers"):
                    self.assertIn("terrain_status=FAILED", result)
                elif mode=="sentinel-unsupported":
                    self.assertIn("sentinel_status=UNSUPPORTED", result)
                    self.assertIn("terrain_status=PASS", result)
                elif mode=="terrain-unsupported":
                    self.assertIn("sentinel_status=PASS", result)
                    self.assertIn("terrain_status=UNSUPPORTED", result)

    def test_mock_qualification_paths(self):
        for mode, code, installs in (
            ("pass", 0, 2), ("unsupported", 3, 2), ("sentinel-unsupported", 3, 2),
            ("terrain-unsupported", 3, 2), ("wrong-code", 1, 2), ("terrain-wrong-code", 1, 2), ("mixed-markers", 1, 2),
            ("duplicate", 1, 2), ("preinstalled", 2, 0), ("not-qemu", 2, 0), ("tampered", 1, 0), ("unlisted-entry", 2, 0),
        ):
            with self.subTest(mode=mode):
                self.exercise(mode, code, installs)

if __name__ == '__main__':
    unittest.main()
