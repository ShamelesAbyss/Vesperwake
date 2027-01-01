"""Local negative controls only. These tests never connect to Android."""
from pathlib import Path
import os
import struct
import zlib
import tempfile
import time
import unittest
from unittest.mock import Mock, patch, call

from production_motion import capture_preflight, compositor_png, burst, motion_guest, override, swipes, diagnostics, parse_diagnostics


class MotionTests(unittest.TestCase):
    def test_input_stays_on_left_grip(self):
        for w, h in ((540, 1120), (988, 960)):
            motions = dict(swipes((0, 0, w, h), 216))
            self.assertEqual(list(motions), ["walk", "run", "west"])
            for label, (_, x, y, end, top, _) in motions.items():
                self.assertEqual(top, y)
                self.assertTrue(0 < end < w//2 and .6*h < y < .9*h)
                self.assertEqual(end < x, label == "west")
            self.assertGreater(motions["run"][3], motions["walk"][3])

    @patch.dict(os.environ, {"GITHUB_ACTIONS": "true", "RUNNER_ENVIRONMENT": "github-hosted"})
    def test_guard_and_restoration(self):
        adb = Mock()
        with self.assertRaises(RuntimeError), motion_guest(adb, "physical"):
            self.fail()
        adb.assert_not_called()
        adb.side_effect = ["1", "34", "Physical size: 1080x2400\nOverride size: 980x1024\n",
                           "Physical density: 420\n", "null", "", "", "", ""]
        with self.assertRaisesRegex(ValueError, "test failure"), motion_guest(adb, "emulator-5554"):
            raise ValueError("test failure")
        self.assertEqual(adb.call_args_list[-3:], [
            call("shell", "wm", "size", "980x1024"), call("shell", "wm", "density", "reset"),
            call("shell", "settings", "delete", "global", "animator_duration_scale")])
        with self.assertRaises(RuntimeError):
            override(Mock(return_value="broken"), "density")

    def test_no_transport_rehearsal_on_upgrade_or_local_device(self):
        adb=Mock()
        args=Mock(previous=True)
        with patch.dict(os.environ, {"GITHUB_EVENT_NAME": "pull_request"}), self.assertRaises(RuntimeError):
            capture_preflight(args, adb, *([None]*7))
        args.previous=None
        with patch.dict(os.environ, {"GITHUB_EVENT_NAME": ""}), self.assertRaises(RuntimeError):
            capture_preflight(args, adb, *([None]*7))
        adb.assert_not_called()

    def test_transport_names_each_verified_baseline(self):
        from production_motion import transport_marker
        for code, title in ((93, "WINGOVER"), (115, "WAYSIDE"), (116, "BOWER"), (117, "SORREL"), (118, "SQUALL"), (119, "HEDGEROW"), (120, "HOMEWARD"), (121, "WINDFALL"), (122, "DIPTYCH"), (123, "THIMBLEWICK"), (124, "GABLE"), (125, "FOXGLOVE"), (126, "BUTTONWOOD"), (127, "GILLSONG"), (128, "SPINDRIFT"), (129, "SILKSTEP"), (130, "MARQUETRY"), (131, "SHUTTLE")):
            self.assertEqual(transport_marker(code), title + "_TRANSPORT_PASS screens=2 gestures=6")
        for code in (None, *range(94, 115), 132):
            with self.subTest(code=code), self.assertRaises(RuntimeError):
                transport_marker(code)

    def test_live_pixels_survive_transport(self):
        for w,h in ((540,1200),(988,1024)):
            row = bytes(range(4)) * (w-1) + b"\x01\x05\x0a\xff"
            header = struct.pack("<4I",w,h,1,1)
            raw = header + row*h
            png = compositor_png(raw)
            self.assertEqual(struct.unpack_from(">II",png,16), (w,h))
            size = struct.unpack_from(">I",png,33)[0]
            self.assertEqual(zlib.decompress(png[41:41+size]), (b"\x00"+row)*h)
            for broken in (raw[:15],raw[:-1],raw+b"x",struct.pack("<4I",w,h,2,1)+row*h):
                with self.assertRaises(RuntimeError):
                    compositor_png(broken)

    @patch("production_motion.compositor_png", side_effect=lambda raw: raw)
    def test_slow_jump_capture_cannot_end_on_the_first_read(self, encode):
        # One observed compact read lasted 975 ms, outlasting a 115 ms tap
        # plus the whole 850 ms tail. Advance the guest clock on reads only.
        clock = 0
        def device(*command, **kwargs):
            nonlocal clock
            if command[0] == "exec-out":
                clock += 975_000_000
                time.sleep(.005)
                return str(clock).encode()
            return b""
        with tempfile.TemporaryDirectory() as tmp, patch("production_motion.time.monotonic_ns",
                side_effect=lambda: clock), patch("production_motion.save_capture",
                side_effect=lambda path, data: {"sha256": data.decode()}):
            result = burst(device, Path(tmp), "compact-jump", ("tap", 4, 5))
            self.assertGreaterEqual(len(result["frames"]), 3)
            self.assertLessEqual(len(result["frames"]), 11)
            self.assertEqual(result["frames"][0]["end"], 975)

    @patch("production_motion.compositor_png", side_effect=lambda raw: raw)
    def test_frozen_sequence_fails(self, encode):
        with tempfile.TemporaryDirectory() as tmp, patch("production_motion.save_capture",
                return_value={"sha256": "identical"}):
            with self.assertRaisesRegex(RuntimeError, "Frozen"):
                burst(Mock(return_value=b""), Path(tmp), "compact-walk", ("tap", 4, 5))

    @patch("production_motion.compositor_png", side_effect=lambda raw: raw)
    def test_changed_late_frames_are_not_a_walk(self, encode):
        def device(*command, **kwargs):
            if command[0] == "exec-out":
                time.sleep(.09)
            return b""
        with tempfile.TemporaryDirectory() as tmp, patch("production_motion.save_capture",
                side_effect=lambda path, data: {"sha256": path.name}):
            with self.assertRaisesRegex(RuntimeError, "during compact-walk"):
                burst(device, Path(tmp), "compact-walk", ("tap", 4, 5))


class DiagnosticTests(unittest.TestCase):
    source = "abc1234" + "a"*33
    labels = ["Game diagnostics", "Installed build", "Vesperwake 0.0.111 · code 111\nstandard · abc1234",
              "Last Hero motion",
              "Essential motion · rest\nLast ground movement · step 3\n"
              "1 pose changes in 2 moving submissions\n0 missing body draws · 5 Vulkan presents\n"
              "Surface 3 / 7 · tick 99\nAndroid animators off · weather reduced",
              "Display", "LUMEN · Direct Vulkan confirmed", "Scenery",
              "Custom · Efficiency\nVista 5 · stars 2 · rain 1\nWet lamp accents off",
              "Reading the figures", "Move along level ground, then pause here.", "Copy report"]

    def test_policy_and_signed_source(self):
        reduced = " ".join(self.labels)
        full = reduced.replace("Essential", "Full").replace("animators off", "animators on")
        counts = parse_diagnostics([full], 111, self.source, False)
        self.assertEqual((counts["profile"], counts["changes"], counts["moving"]), ("Efficiency", 1, 2))
        for text in (reduced, full.replace("abc1234", "def8888"), full.replace("111", "100"),
                     full.replace("1 pose", "0 pose"), full.replace("step 3", "none"),
                     full.replace("confirmed", "unconfirmed"), full.replace("animators on", "animators off"),
                     full.replace("Efficiency", ""), full.replace("moving submissions", "moving")):
            with self.assertRaises(RuntimeError):
                parse_diagnostics([text], 111, self.source, False)

    def test_last_lantern_preserves_version_code_and_source_binding(self):
        final = " ".join(self.labels).replace("0.0.111", "0.1.0").replace("code 111", "code 133")
        counts = parse_diagnostics([final], 133, self.source, True)
        self.assertEqual((counts["changes"], counts["moving"]), (1, 2))
        for wrong in (final.replace("0.1.0", "0.0.133"), final.replace("code 133", "code 132"),
                      final.replace("abc1234", "def8888")):
            with self.assertRaises(RuntimeError):
                parse_diagnostics([wrong], 133, self.source, True)

    def test_scroll_and_resume(self):
        make = lambda label: dict(text=label, bounds="[10,20][330,68]")
        pane = {"class":"android.widget.ScrollView", "scrollable":"true", "bounds":"[0,60][360,640]"}
        nodes = Mock(side_effect=[[pane, *map(make, self.labels[:5])],
                                  [pane, *map(make, self.labels[4:9])],
                                  [pane, *map(make, self.labels[8:])]])
        adb, tap, setting, settle = Mock(), Mock(), Mock(), Mock()
        with patch("production_motion.save_capture", return_value={}), patch("production_motion.time.sleep"):
            record = diagnostics(Path("fixture"), "reduced", 111, self.source,
                                 adb, Mock(), tap, setting, nodes, settle)
        self.assertEqual(len(record["pages"]), 3)
        self.assertEqual(record["counters"]["mode"], "Essential motion")
        self.assertEqual(tap.call_args_list, [call("Pause"), call("Back to pause"), call("Resume expedition")])
        setting.assert_called_once_with("Game diagnostics")
        settle.assert_called_once()
