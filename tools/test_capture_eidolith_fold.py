"""Fail-closed fake-device tests; no device/ADB access."""
import tempfile
import unittest
from pathlib import Path

from capture_eidolith_fold import BASE, MODEL, SEQUENCE, digest, next_slot, take


class Capture(unittest.TestCase):
    def setUp(self):
        self.package = BASE + ".preview.eidolith"
        self.window = self.package + "/.MainActivity"
        self.path = "/data/app/~~hash/package-abcd==/base.apk"
        self.fp = "google/rango/rango:17/ABC/123:user/release-keys"
        self.hash = "1" * 64
        self.plan = {"candidate": {"package": self.package, "window": self.window,
                                   "apk_sha256": self.hash},
                     "procedure": {"build_fingerprint": self.fp, "render_width_px": 2076,
                                   "render_height_px": 2152, "density_dpi": 420,
                                   "refresh_hz": 60, "warmup_seconds": 2, "capture_seconds": 5}}
        self.calls = []
        self.waits = []
        self.responses = {
            ("get-state",): "device",
            ("shell", "getprop", "ro.kernel.qemu"): "",
            ("shell", "getprop", "ro.boot.qemu"): "0",
            ("shell", "getprop", "ro.build.fingerprint"): self.fp,
            ("shell", "getprop", "ro.product.model"): MODEL,
            ("shell", "getprop", "ro.product.manufacturer"): "Google",
            ("shell", "getprop", "ro.product.cpu.abilist"): "arm64-v8a",
            ("shell", "cmd", "display", "get-displays"):
                'Display id 0: DisplayInfo{"Built-in", displayId 0, real 2076 x 2152, '
                'renderFrameRate 60.0, density 420 (420 x 420) dpi, state ON, type INTERNAL,}',
            ("shell", "pm", "path", self.package): "package:" + self.path,
            ("shell", "toybox", "sha256sum", self.path): self.hash + " " + self.path,
            ("shell", "dumpsys", "window", "windows"): "mCurrentFocus=Window{abc u0 " + self.window + "}",
            ("shell", "pidof", self.package): "123",
            ("shell", "dumpsys", "gfxinfo", self.package): "Stats since: 500ns",
            ("shell", "dumpsys", "gfxinfo", self.package, "reset"): "",
            ("shell", "dumpsys", "gfxinfo", self.package, "framestats"): self.trace(100),
        }

    def trace(self, count, epoch=1000):
        return (f"** Graphics info for pid 123 [{self.package}] **\nStats since: {epoch}ns\n"
                "Window: com.unrelated/.Private\nWindow: " + self.window + "\n---PROFILEDATA---\n"
                "Flags,IntendedVsync,FrameCompleted\n" +
                "\n".join(f"0,{n*20000000},{n*20000000+18000000}" for n in range(1, count + 1)) +
                "\n---PROFILEDATA---\n")

    def run_device(self, *parts):
        self.calls.append(parts)
        return self.responses[parts]

    def take(self):
        return take(self.run_device, "candidate", self.plan, self.waits.append)

    def test_capture_minimizes_output_and_only_resets_hwui(self):
        raw = self.take()
        self.assertIn(self.window.encode(), raw)
        self.assertNotIn(b"com.unrelated", raw)
        self.assertEqual(self.waits, [2, 5])
        commands = [call for call in self.calls if call[-1] == "reset"]
        self.assertEqual(commands, [("shell", "dumpsys", "gfxinfo", self.package, "reset")])
        for call in self.calls:
            self.assertNotIn(call[1:3], (("pm", "clear"), ("am", "start"), ("wm", "size")))

    def test_emulator_stops_before_app_queries(self):
        self.responses["shell", "getprop", "ro.boot.qemu"] = "1"
        with self.assertRaisesRegex(ValueError, "Emulator"):
            self.take()
        self.assertFalse(any(call[1:2] == ("pm",) for call in self.calls))

    def test_wrong_model_stops_before_app_queries(self):
        self.responses["shell", "getprop", "ro.product.model"] = "Pixel 10 Pro"
        with self.assertRaisesRegex(ValueError, "Hardware"):
            self.take()
        self.assertFalse(any(call[1:2] == ("pm",) for call in self.calls))

    def test_wrong_apk_no_reset(self):
        self.responses["shell", "toybox", "sha256sum", self.path] = "0" * 64 + " " + self.path
        with self.assertRaisesRegex(ValueError, "artifact"):
            self.take()
        self.assertFalse(any(call[-1] == "reset" for call in self.calls))

    def test_forged_apk_path_no_shell_command(self):
        self.responses["shell", "pm", "path", self.package] = "package:" + self.path + "; date"
        with self.assertRaisesRegex(ValueError, "base.apk"):
            self.take()
        self.assertFalse(any(call[1:2] == ("toybox",) for call in self.calls))

    def test_refresh_mismatch_no_reset(self):
        self.plan["procedure"]["refresh_hz"] = 120
        with self.assertRaisesRegex(ValueError, "refresh"):
            self.take()
        self.assertFalse(any(call[-1] == "reset" for call in self.calls))

    def test_wrong_focus_no_reset(self):
        self.responses["shell", "dumpsys", "window", "windows"] = "mCurrentFocus=null"
        with self.assertRaisesRegex(ValueError, "foreground"):
            self.take()
        self.assertFalse(any(call[-1] == "reset" for call in self.calls))

    def test_stale_epoch_refused(self):
        self.responses["shell", "dumpsys", "gfxinfo", self.package, "framestats"] = self.trace(100, 500)
        with self.assertRaisesRegex(ValueError, "stale"):
            self.take()

    def test_undersampled_refused(self):
        self.responses["shell", "dumpsys", "gfxinfo", self.package, "framestats"] = self.trace(79)
        with self.assertRaisesRegex(ValueError, "Insufficient"):
            self.take()

    def test_abba_plan_and_orphan_trace(self):
        self.assertEqual(SEQUENCE, ("baseline", "candidate", "candidate", "baseline") * 2)
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            self.assertEqual(next_slot(folder, digest(b"plan")), (1, []))
            (folder / "03.txt").touch()
            with self.assertRaisesRegex(ValueError, "gapped"):
                next_slot(folder, digest(b"plan"))


if __name__ == "__main__":
    unittest.main()
