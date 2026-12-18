# SPDX-License-Identifier: Apache-2.0
import unittest
from eidolith_live_export_trace import analyze, CPU


class FieldTraceTests(unittest.TestCase):
    def evidence(self,n=33):
        rows=[]
        for i in range(n):
            t=100*i+1
            rows.append(dict(seq=i,phase="warm" if i else "cold",state="ready",before_submit_ns=t,
                             submit_return_ns=t+10,fence_seen_ns=t+20+i,take_return_ns=t+25+i))
        return dict(route="vulkan_owned_ahb_export",scope="hosted_disposable_qemu",clock="boottime",
                    base_commit="a"*40,apk_sha256="b"*64,samples=rows)

    def test_cold_and_warm_exact(self):
        done=analyze(self.evidence())
        self.assertEqual(done["distributions"]["cold"]["submit_to_observed_fence"]["samples"],1)
        self.assertEqual(done["distributions"]["warm"]["submit_to_observed_fence"],
                         {"samples":32,"p50_ns":26,"p95_ns":41,"p99_ns":42})
        self.assertTrue(done["whole_run_qualified"])
        self.assertEqual(done["gpu_duration"],"unmeasured")

    def test_interrupted_metrics_are_partial_not_qualified(self):
        x=self.evidence()
        x["samples"][-1]=dict(seq=32,phase="warm",state="device_lost")
        done=analyze(x)
        self.assertFalse(done["whole_run_qualified"])
        self.assertEqual(done["counts"]["device_lost"],1)
        self.assertEqual(done["distributions"]["warm"]["submit_to_observed_fence"]["samples"],31)
        x["samples"][-1]["fence_seen_ns"]=0
        with self.assertRaises(ValueError): analyze(x)

    def test_route_overlap_and_bad_sequence_rejected(self):
        x=self.evidence()
        x["route"]="android_ahb_import"
        with self.assertRaises(ValueError): analyze(x)
        x=self.evidence();x["samples"][1]["before_submit_ns"]=10
        with self.assertRaises(ValueError): analyze(x)
        x=self.evidence();x["samples"][1]["seq"]=0
        with self.assertRaises(ValueError): analyze(x)

    def test_native_wall_is_separate_and_absent_on_older_receipts(self):
        self.assertNotIn("submit_host_cpu_wall_ns", analyze(self.evidence()))
        x=self.evidence()
        for row in x["samples"]: row["submit_cpu_ns"]=dict.fromkeys(CPU,1)
        result=analyze(x)
        self.assertEqual(result["submit_host_cpu_wall_ns"]["cold"]["unattributed"]["p50_ns"],4)
        self.assertEqual(result["submit_host_cpu_wall_ns"]["warm"]["queue_submit"]["samples"],32)
        self.assertEqual(result["window_fps"],"unmeasured")
        x["samples"][1]["submit_cpu_ns"]["queue_submit"]=10
        with self.assertRaises(ValueError): analyze(x)
        del x["samples"][1]["submit_cpu_ns"]
        with self.assertRaises(ValueError): analyze(x)

    def test_short_trace_is_not_a_performance_gate(self):
        self.assertFalse(analyze(self.evidence(3))["whole_run_qualified"])


if __name__=="__main__":
    unittest.main()
