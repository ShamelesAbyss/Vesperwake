# SPDX-License-Identifier: Apache-2.0
import json
from unittest.mock import patch
from pathlib import Path
import tempfile
import unittest
from xml.etree import ElementTree as ET

import smoke_eidolith_preview as smoke
from test_verify_eidolith_fold_report import clean, native, encoded


RECEIPT = {'abi': 'x86_64',
 'apk_sha256': '795a1a58250455c095a78b2f25641d06387181f876444c89e813914b01fe658d',
 'certificate_sha256': '3668f999a97fab8a7c03cd5138afbbd21813079cce695bca913990c0b578a377',
 'checkout_sha': '3723e1ea76ca0242a03e2c698b46c8a4e25fcca5',
 'elf_loads': 3,
 'package_contract': 'passed',
 'physical_verified': False,
 'runtime_verified': False,
 'scope': 'debug-package-only'}


def session():
    report = native()
    report.update(source_revision=smoke.BASE, android_api=35, last_verified_write_ordinal=2)
    return report


class Smoke(unittest.TestCase):
    def exercise(self, report, abi="x86_64", name="fresh", extra="", restored=4, labels=None,
                 gpu="GLES: Google, Android Emulator OpenGL ES Translator (NVIDIA RTX), OpenGL ES 3.2"):
        calls = []
        props = {"ro.boot.qemu.avd_name": name, "ro.kernel.qemu": "1",
                 "ro.boot.qemu": "", "ro.build.version.sdk": "35", "ro.product.cpu.abi": abi}
        native_label = "EIDOLITH Vulkan terrain · Canvas composition"
        before, mined, after = labels or [native_label] * 3
        screens = iter([(3, ""), (3, before), (4, mined), "Pause",
                        "Save and reopen Fold test world", "Save and reopen",
                        (restored, ""), (restored, after), "Pause",
                        "Export EIDOLITH gameplay report", "SAVE"])

        def fake(*args):
            calls.append(args)
            if args[:2] == ("shell", "getprop"):
                return props[args[2]].encode()
            if args[1:] == ("dumpsys", "SurfaceFlinger"):
                return gpu.encode()
            if args[1] == "pm":
                return ("package:android" + extra).encode()
            if args[1] == "test":
                return b"absent" if "!" in args else b"ready"
            if args[0] == "install":
                return b"Success\n"
            if args[1] == "am":
                return b"Status: ok"
            if args[1] == "uiautomator":
                return b"UI hierchary dumped to: file"
            if args[1] == "cat":
                if args[2] == smoke.DOWNLOAD:
                    return encoded(report)
                root = ET.Element("hierarchy")
                screen = next(screens)
                pkg = "com.android.documentsui" if screen == "SAVE" else smoke.PACKAGE
                if isinstance(screen, tuple):
                    screen, label = screen
                    if label:
                        ET.SubElement(root, "node", text=label, package=pkg)
                    for key in ("Earth", "Moss", "Stone", "Lumen"):
                        count = screen if key == "Moss" else 0
                        ET.SubElement(root, "node", {"content-desc": f"{key}, {count} available",
                                                     "package": pkg})
                else:
                    ET.SubElement(root, "node", text=screen, package=pkg, enabled="true",
                                  bounds="[2,4][6,8]")
                    if screen == "SAVE":
                        ET.SubElement(root, "node", text=smoke.FILE, package=pkg)
                return ET.tostring(root)
            return b""

        with tempfile.TemporaryDirectory() as tmp:
            try:
                with patch.object(smoke.time, "sleep"):
                    result = smoke.play(fake, "candidate.apk", Path(tmp), "fresh")
            finally:
                self.calls = calls
            self.assertEqual((Path(tmp)/smoke.FILE).read_bytes(), encoded(report))
            stages = json.loads((Path(tmp)/"renderer-by-stage.json").read_text())
            self.assertEqual(set(stages), {"before", "mined", "reopened"})
            self.assertEqual(result["renderer_by_stage"], stages)
            self.assertEqual([c for c in calls if c[0] == "install"], [("install","candidate.apk")])
            self.assertTrue(any("android.intent.category.LAUNCHER" in c for c in calls))
            self.assertTrue(any(c[-2:] == ("KEYCODE_K","KEYCODE_E") for c in calls))
            self.assertEqual(sum(c[1:3] == ("input","tap") for c in calls), 6)
            return result["status"]

    def test_software_or_unknown_gpu_stops_before_install(self):
        for gpu in ("", "GLES: Google, SwiftShader, OpenGL ES 3.2",
                    "GLES: Mesa, llvmpipe (Intel), OpenGL ES 3.1",
                    "GLES: Unknown, OpenGL ES 3.1"):
            with self.subTest(gpu=gpu), self.assertRaisesRegex(ValueError, "guest GPU"):
                self.exercise(session(), gpu=gpu)
            self.assertFalse(any(c[0] == "install" for c in self.calls))

    def test_exact_run_receipt_still_requires_payload_validation(self):
        with patch.object(smoke.hashlib, "file_digest") as digest, patch.object(smoke, "apk_payload") as payload:
            digest.return_value.hexdigest.return_value = RECEIPT["apk_sha256"]
            fixture = Path(__file__)
            self.assertEqual(smoke.qualify(fixture, RECEIPT), RECEIPT["apk_sha256"])
            payload.assert_called_once_with(fixture, "x86_64")
            payload.side_effect = ValueError("invalid ELF")
            with self.assertRaisesRegex(ValueError, "invalid ELF"):
                smoke.qualify(fixture, RECEIPT)

    def test_replaced_receipt_and_matching_apk_fail_before_payload(self):
        fixture = Path(__file__)
        replacement = smoke.hashlib.sha256(fixture.read_bytes()).hexdigest()
        with patch.object(smoke, "apk_payload") as payload:
            for change in (dict(apk_sha256=replacement), dict(certificate_sha256="0"*64),
                           dict(runtime_verified=True), dict(abi="arm64-v8a"),
                           dict(checkout_sha="d248550e0c346b3f7bf3ecf892647f8cbf66666c")):
                with self.subTest(change=change), self.assertRaisesRegex(ValueError, "unexpected qualification"):
                    smoke.qualify(fixture, RECEIPT | change)
            payload.assert_not_called()

    def test_previous_build_report_rejected(self):
        report = session() | dict(source_revision="d248550e0c346b3f7bf3ecf892647f8cbf66666c")
        with self.assertRaises(ValueError):
            self.exercise(report)

    def test_player_route(self):
        self.assertEqual(self.exercise(session()), "native")

    def test_recovery_after_native(self):
        report = session()
        report.update(latest_observed_backend="NO_NATIVE_DRAW",
                      canvas_terrain_only=report["native_terrain_present"])
        self.assertEqual(self.exercise(report, labels=[
            "EIDOLITH Vulkan terrain · Canvas composition",
            "EIDOLITH Vulkan terrain · Canvas composition",
            "Canvas recovery: no visible native terrain",
        ]), "canvas-recovery")

    def test_cumulative_native_intervals_cannot_certify_a_missing_or_canvas_stage(self):
        for stage in range(3):
            for label in ("", "Canvas recovery: no visible native terrain", "Renderer not observed"):
                labels = ["EIDOLITH Vulkan terrain · Canvas composition"] * 3
                labels[stage] = label
                with self.subTest(stage=stage, label=label):
                    self.assertEqual(self.exercise(session(), labels=labels), "inconclusive")

    def test_canvas_only_without_an_endpoint(self):
        report = session()
        report.update(latest_observed_backend="NO_ENDPOINT", native_status_snapshot=None,
                      canvas_terrain_only=report["native_terrain_present"],
                      native_terrain_present=clean()["native_terrain_present"])
        self.assertEqual(self.exercise(report, labels=[
            "Canvas recovery: native endpoint unavailable"] * 3), "canvas-recovery")

    def test_guest_rejected_before_install(self):
        for bad in [dict(abi="arm64-v8a"), dict(name="existing"),
                    dict(extra="\npackage:"+smoke.PACKAGE)]:
            with self.assertRaises(ValueError):
                self.exercise(session(), **bad)
            self.assertFalse(any(c[0] == "install" for c in self.calls))

    def test_inventory_lost(self):
        with self.assertRaisesRegex(ValueError, "stock"):
            self.exercise(session(), restored=3)

    def test_bad_receipts(self):
        for change in [dict(last_verified_write_ordinal=3), dict(source_revision="c"*40),
                       dict(latest_observed_backend="UNKNOWN"), dict(sampling_cap_reached=True)]:
            with self.assertRaises(ValueError):
                self.exercise(session() | change)
        for key in ("MINE", "OPEN_FAILED", "SAVE_FAILED", "OPEN_COMMITTED"):
            report = session()
            report["events"][key] += 1
            with self.assertRaises(ValueError):
                self.exercise(report)

    def test_untrusted_apk(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk = Path(tmp)/"wrong.apk"
            apk.write_bytes(b"unrelated")
            with self.assertRaisesRegex(ValueError, "APK differs"):
                smoke.qualify(apk, RECEIPT)
            with self.assertRaisesRegex(ValueError, "receipt"):
                smoke.qualify(apk, dict(checkout_sha=smoke.BASE, package_contract="passed",
                                        abi="x86_64", apk_sha256="0"*64))
