import hashlib
import json
from pathlib import Path
import tempfile
import unittest

from compare_eidolith_frame_runs import compare

WINDOW = "com.example/.RealField"
PROCEDURE = {
    "device_class":"emulator","device_model":"Android SDK built for x86_64",
    "build_fingerprint":"Android/sdk_phone64_x86_64/emu64x:15/test-keys",
    "render_width_px":1200,"render_height_px":540,"density_dpi":210,"refresh_hz":60,
    "scene":"seed 8, fixed-input replay","workload_sha256":"e"*64,
    "capture_seconds":15,"warmup_seconds":5,"capture_lifecycle":"warmup-reset-sample",
}


def fixture(start, interval, count=96):
    rows = [f"{0},{start+i*16_666_667},{start+i*16_666_667+interval}," for i in range(count)]
    return "\n".join([f"Window: {WINDOW}","---PROFILEDATA---",
                      "Flags,IntendedVsync,FrameCompleted,",*rows,"---PROFILEDATA---"])+"\n"


class MatchedPairs(unittest.TestCase):
    def setUp(self):
        holder = tempfile.TemporaryDirectory()
        self.addCleanup(holder.cleanup)
        self.folder = Path(holder.name)
        self.paths = []
        self.manifests = []
        for side in range(2):
            identity = {"source_commit":str(side+1)*40,"apk_sha256":str(side+1)*64,
                        "renderer":"canvas" if side==0 else "vulkan"}
            runs = []
            for i in range(4):
                trace = self.folder/f"trace-{side}-{i}.txt"
                trace.write_text(fixture(10000+side*10+i, 20_000_000-side*7_000_000+i*100_000))
                runs.append({"pair":f"pair{i}","order":(i+side)%2+1,"path":trace.name,
                             "window":WINDOW,"sha256":hashlib.sha256(trace.read_bytes()).hexdigest()})
            manifest = {"schema_version":1,"identity":identity,"procedure":dict(PROCEDURE),"runs":runs}
            self.manifests.append(manifest)
            self.paths.append(self.folder/f"manifest-{side}.json")

    def report(self):
        for path,value in zip(self.paths,self.manifests):
            path.write_text(json.dumps(value))
        return compare(*self.paths)

    def test_counterbalanced_deltas_are_per_pair_not_pooled(self):
        result = self.report()
        self.assertEqual(result["pair_count"],4)
        self.assertEqual(result["paired_summary"]["p95_ms"]["median_paired_delta"],-7)
        self.assertEqual(result["paired_summary"]["slow_frame_fraction"]["median_paired_delta"],-1)
        self.assertEqual(result["paired_summary"]["p95_ms"]["candidate_lower_pairs"],4)
        self.assertIn("not presented FPS",result["measurement"])

    def test_refuse_different_viewport(self):
        self.manifests[1]["procedure"]["render_width_px"] = 1000
        with self.assertRaisesRegex(ValueError,"refusing deltas: render_width_px"):
            self.report()

    def test_refuse_emulator_claimed_as_physical(self):
        self.manifests[1]["procedure"]["device_class"] = "physical"
        with self.assertRaisesRegex(ValueError,"cannot be declared physical"):
            self.report()

    def test_refuse_repeated_trace_and_bad_identity(self):
        b = self.manifests[1]["runs"][0]
        b["sha256"] = "f"*64
        with self.assertRaisesRegex(ValueError,"SHA-256 mismatch"):
            self.report()
        a = self.manifests[0]["runs"][0]
        b.update(path=a["path"],sha256=a["sha256"])
        with self.assertRaisesRegex(ValueError,"identical trace"):
            self.report()

    def test_refuse_unbalanced_and_short(self):
        for side,value in enumerate(self.manifests):
            for run in value["runs"]:
                run["order"] = side+1
        with self.assertRaisesRegex(ValueError,"not counterbalanced"):
            self.report()
        for side,value in enumerate(self.manifests):
            for i,run in enumerate(value["runs"]):
                run["order"] = (i+side)%2+1
        run = self.manifests[0]["runs"][0]
        data = fixture(10000,20_000_000,20).encode()
        (self.folder/run["path"]).write_bytes(data)
        run["sha256"] = hashlib.sha256(data).hexdigest()
        with self.assertRaisesRegex(ValueError,"fewer than 80"):
            self.report()

    def test_refuse_unsafe_relative_path(self):
        self.manifests[0]["runs"][0]["path"] = "../outside.txt"
        with self.assertRaisesRegex(ValueError,"within manifest folder"):
            self.report()


if __name__ == "__main__":
    unittest.main()
