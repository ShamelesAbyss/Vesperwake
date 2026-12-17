#!/usr/bin/env python3
"""TEST DATA ONLY: synthetic timestamps below are not Vesperwake measurements."""
import contextlib
import io
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from analyze_frame_evidence import LONG_MAX, main, metrics, parse_trace

HEADER = "Flags,IntendedVsync,Vsync,FrameCompleted,"


def block(rows, header=HEADER, window="test-window", closed=True):
    """Build TEST DATA, not a captured device measurement."""
    prefix = "" if window is None else f"Window: {window}\n"
    return prefix + "---PROFILEDATA---\n" + header + "\n" + "\n".join(rows) + "\n" + (
        "---PROFILEDATA---\n" if closed else "")


def row(duration_ms, intended=1000000000, flags=0):
    return f"{flags},{intended},{intended},{intended + int(duration_ms * 1000000)},"


class ParserTests(unittest.TestCase):
    def assert_accounting(self, report):
        counts = report["parse"]
        self.assertEqual(counts["candidate_rows"], counts["accepted_rows"] +
                         counts["excluded_row_count"] + counts["duplicate_rows"] +
                         counts["skipped_window_rows"])
        self.assertEqual(counts["accepted_rows"], report["metrics"]["sample_count"])
        self.assertEqual(counts["excluded_row_count"], sum(counts["excluded_rows"].values()))

    def test_legacy_and_new_reordered_headers(self):
        legacy = block([row(12)], window="legacy")
        modern = block(["1300000000,0,1200000000,16000000,9,9223372036854775807"],
                       header="FrameCompleted,Flags,IntendedVsync,FrameInterval,FrameTimelineVsyncId,GpuCompleted",
                       window="modern")
        result = parse_trace(legacy + modern)
        self.assertEqual(result["metrics"]["sample_count"], 2)
        self.assertEqual(result["metrics"]["p50_ms"], 12)
        self.assertEqual(result["metrics"]["p95_ms"], 100)
        self.assertEqual(result["parse"]["valid_headers"], 2)
        self.assert_accounting(result)

    def test_whitespace_crlf_and_terminal_comma(self):
        text = block([" 0 , 1000000000 , 1000000000 , 1010000000 , "])
        result = parse_trace(text.replace("\n", "\r\n"))
        self.assertEqual(result["metrics"]["p50_ms"], 10)
        self.assert_accounting(result)

    def test_all_exclusion_categories_are_counted(self):
        rows = [row(10), row(11, flags=1), row(12, flags=-1),
                f"0,1000000000,1000000000,{LONG_MAX},",
                f"0,1000000000,1000000000,{LONG_MAX + 1},",
                f"0,{LONG_MAX},{LONG_MAX},{LONG_MAX},",
                "0,0,0,1000000,", "0,-5,-5,10,", "0,1000000000,0,0,",
                "0,1000000000,0,-1,", "0,100,100,100,", "0,100,100,99,",
                "0,NaN,1,2,", "0,1,1,Infinity,", "0,1.5,1,2,", "0,1e9,1,2,",
                "0,1,1,2,broken", "0,1,2,", "0,1,,2,", "garbled line",
                '"unterminated']
        result = parse_trace(block(rows))
        reasons = result["parse"]["excluded_rows"]
        self.assertEqual(result["metrics"]["sample_count"], 1)
        self.assertEqual(reasons["flagged"], 2)
        self.assertEqual(reasons["pending_or_sentinel_timestamp"], 3)
        self.assertEqual(reasons["non_positive_timestamp"], 4)
        self.assertEqual(reasons["completion_not_after_intended_vsync"], 2)
        self.assertEqual(reasons["non_integer_value"], 5)
        self.assertEqual(reasons["wrong_column_count"], 3)
        self.assertEqual(reasons["malformed_csv"], 1)
        self.assert_accounting(result)

    def test_extra_columns_are_validated_but_not_timed(self):
        result = parse_trace(block(["0,100,105,200,NaN"],
                                  header="Flags,IntendedVsync,Vsync,FrameCompleted,GpuCompleted"))
        self.assertEqual(result["parse"]["excluded_rows"]["non_integer_value"], 1)
        self.assertIsNone(result["metrics"]["p50_ms"])

    def test_precise_ns_subtraction_beyond_float_integer_precision(self):
        start = 9007199254740993
        result = parse_trace(block([f"0,{start},{start},{start + 1},"]))
        self.assertEqual(result["metrics"]["p50_ms"], 0.000001)

    def test_missing_and_invalid_headers_do_not_assume_column_positions(self):
        invalid = block(["0,1,2"], header="Flags,IntendedVsync")
        repeated_name = block(["0,1,2,3"], header="Flags,IntendedVsync,FrameCompleted,Flags")
        no_header = "---PROFILEDATA---\n0,1,2\n---PROFILEDATA---\n"
        result = parse_trace(invalid + repeated_name + no_header)
        self.assertEqual(result["parse"]["invalid_headers"], 2)
        self.assertEqual(result["parse"]["excluded_rows"]["missing_valid_header"], 3)
        self.assertIsNone(result["metrics"]["p99_ms"])
        self.assert_accounting(result)

    def test_repeated_and_invalid_header_cannot_reuse_stale_mapping(self):
        result = parse_trace(block([row(10), HEADER, row(11), "Flags,IntendedVsync", row(12)]))
        self.assertEqual(result["parse"]["valid_headers"], 2)
        self.assertEqual(result["parse"]["invalid_headers"], 1)
        self.assertEqual(result["parse"]["accepted_rows"], 2)
        self.assertEqual(result["parse"]["excluded_rows"]["missing_valid_header"], 1)
        self.assert_accounting(result)

    def test_duplicates_within_same_window_across_blocks_keep_first(self):
        result = parse_trace(block([row(10), row(10)]) + block([row(10), row(20)]))
        self.assertEqual(result["metrics"]["sample_count"], 2)
        self.assertEqual(result["parse"]["duplicate_rows"], 2)
        self.assertEqual(result["windows"][0]["sections"], [1, 2])
        self.assert_accounting(result)

    def test_same_timing_in_distinct_windows_is_retained_and_counted(self):
        result = parse_trace(block([row(10)], window="a") + block([row(10)], window="b"))
        self.assertEqual(result["parse"]["duplicate_rows"], 0)
        self.assertEqual(result["parse"]["cross_window_same_timing_rows"], 1)
        self.assertEqual(result["metrics"]["sample_count"], 2)
        self.assertEqual(len(result["windows"]), 2)
        self.assertTrue(any("pooled" in warning for warning in result["warnings"]))
        self.assert_accounting(result)

    def test_unnamed_sections_are_not_assumed_to_be_same_window(self):
        result = parse_trace(block([row(10), row(10)], window=None) + block([row(10)], window=None))
        self.assertEqual(result["parse"]["duplicate_rows"], 1)
        self.assertEqual(result["metrics"]["sample_count"], 2)
        self.assertEqual([w["window"] for w in result["windows"]], [None, None])
        self.assert_accounting(result)

    def test_concatenated_dump_does_not_inherit_window(self):
        result = parse_trace(block([row(10)]) + "** Graphics info for pid 1 [TEST DATA] **\n" +
                             block([row(10)], window=None))
        self.assertEqual([w["window"] for w in result["windows"]], ["test-window", None])

    def test_window_filter_preserves_errors_from_other_window(self):
        text = block([row(10)], window="a") + block([row(20), "broken"], window="b")
        result = parse_trace(text, window_filter="a")
        self.assertEqual(result["metrics"]["p50_ms"], 10)
        self.assertEqual(result["parse"]["skipped_window_rows"], 1)
        self.assertEqual(result["parse"]["excluded_rows"]["wrong_column_count"], 1)
        self.assertEqual(len(result["windows"]), 1)
        self.assert_accounting(result)
        empty = parse_trace(text, window_filter="not a partial match")
        self.assertEqual(empty["metrics"]["sample_count"], 0)
        self.assertIsNone(empty["metrics"]["slow_frame_fraction"])
        self.assert_accounting(empty)

    def test_unterminated_block_salvages_rows_with_visible_issue(self):
        result = parse_trace(block([row(10)], closed=False))
        self.assertEqual(result["metrics"]["sample_count"], 1)
        self.assertEqual(result["parse"]["structural_issues"]["unterminated_profile_sections"], 1)
        self.assert_accounting(result)

    def test_non_profile_summary_is_not_used_as_frame_data(self):
        result = parse_trace("Total frames rendered: 1000\n95th percentile: 9ms\n" + row(20))
        self.assertEqual(result["parse"]["candidate_rows"], 0)
        self.assertEqual(result["metrics"]["sample_count"], 0)
        self.assertIsNone(result["metrics"]["p95_ms"])


class MetricTests(unittest.TestCase):
    def test_nearest_rank_not_interpolation(self):
        result = metrics([40_000_000, 10_000_000, 20_000_000, 30_000_000])
        self.assertEqual(result["p50_ms"], 20)
        self.assertEqual(result["p95_ms"], 40)
        self.assertEqual(result["p99_ms"], 40)
        self.assertEqual(result["slow_frame_fraction"], 0.75)
        self.assertIsNone(result["one_percent_low_fps"])

    def test_integer_rank_boundaries(self):
        result = metrics(list(range(1_000_000, 101_000_000, 1_000_000)))
        self.assertEqual((result["p50_ms"], result["p95_ms"], result["p99_ms"]), (50, 95, 99))
        one = metrics([1_234_567])
        self.assertEqual(one["p50_ms"], one["p99_ms"])

    def test_strict_budget_boundary_and_60hz_ns_resolution(self):
        result = metrics([19_999_999, 20_000_000, 20_000_001], 50)
        self.assertEqual(result["slow_frame_count"], 1)
        sixty = metrics([16_666_666, 16_666_667])
        self.assertEqual(sixty["slow_frame_count"], 1)

    def test_empty_is_null_not_fake_zero(self):
        result = metrics([])
        self.assertEqual(result["sample_count"], 0)
        self.assertTrue(all(value is None for key, value in result.items() if key != "sample_count"))

    def test_invalid_budgets(self):
        for hz in (0, -1, float("inf"), float("nan"), 1e-320):
            with self.subTest(hz=hz), self.assertRaises(ValueError):
                metrics([], hz)


class CLITests(unittest.TestCase):
    def invoke(self, arguments):
        stdout, stderr = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(stderr):
            try:
                code = main(arguments)
            except SystemExit as error:
                code = error.code
        return code, stdout.getvalue(), stderr.getvalue()

    def test_json_stdout_and_sha_and_single_metadata(self):
        with TemporaryDirectory() as directory:
            trace = Path(directory) / "TEST-DATA.txt"
            trace.write_text(block([row(10)]), encoding="utf-8")
            code, out, err = self.invoke([str(trace), "--label", "TEST DATA", "--json", "-"])
            self.assertEqual(code, 0, err)
            report = json.loads(out)
            self.assertEqual(report["schema_version"], 1)
            self.assertEqual(report["traces"][0]["metadata"]["label"], "TEST DATA")
            self.assertEqual(len(report["traces"][0]["sha256"]), 64)
            self.assertEqual(report["traces"][0]["input"], "TEST-DATA.txt")
            self.assertNotIn(directory, out)
            self.assertNotIn("comparison", report)
            self.assertNotIn("NaN", out)

    def test_json_file_and_concise_console(self):
        with TemporaryDirectory() as directory:
            trace, output = Path(directory) / "TEST-DATA.txt", Path(directory) / "result.json"
            trace.write_text(block([row(10)]), encoding="utf-8")
            code, out, err = self.invoke([str(trace), "--json", str(output)])
            self.assertEqual(code, 0, err)
            self.assertIn("p50/p95/p99=10.000/10.000/10.000 ms", out)
            self.assertIn("Not GPU/presentation timing or FPS", out)
            self.assertEqual(json.loads(output.read_text())["traces"][0]["metrics"]["sample_count"], 1)

    def test_empty_and_all_bad_traces_exit_one_but_emit_json(self):
        with TemporaryDirectory() as directory:
            trace = Path(directory) / "TEST-DATA.txt"
            for text in ("", block([row(10, flags=1)])):
                trace.write_text(text, encoding="utf-8")
                code, out, _ = self.invoke([str(trace), "--json", "-"])
                self.assertEqual(code, 1)
                self.assertIsNone(json.loads(out)["traces"][0]["metrics"]["p50_ms"])

    def test_missing_input_and_invalid_encoding_exit_two(self):
        with TemporaryDirectory() as directory:
            trace = Path(directory) / "missing.txt"
            self.assertEqual(self.invoke([str(trace)])[0], 2)
            trace.write_bytes(b"\xff")
            self.assertEqual(self.invoke([str(trace)])[0], 2)

    def test_existing_json_or_input_is_never_overwritten(self):
        with TemporaryDirectory() as directory:
            trace = Path(directory) / "TEST-DATA.txt"
            original = block([row(10)])
            trace.write_text(original, encoding="utf-8")
            code, _, _ = self.invoke([str(trace), "--json", str(trace)])
            self.assertEqual(code, 2)
            self.assertEqual(trace.read_text(), original)
            link = Path(directory) / "output-link.json"
            link.symlink_to(trace)
            self.assertEqual(self.invoke([str(trace), "--json", str(link)])[0], 2)
            self.assertEqual(trace.read_text(), original)

    def test_comparison_explicit_metadata_and_deltas(self):
        with TemporaryDirectory() as directory:
            before, after = Path(directory) / "before.txt", Path(directory) / "after.txt"
            before.write_text(block([row(20)]), encoding="utf-8")
            after.write_text(block([row(10)]), encoding="utf-8")
            args = [str(before), "--compare", str(after), "--json", "-"]
            self.assertEqual(self.invoke(args)[0], 2)
            for prefix, label in (("", "TEST DATA before"), ("compare-", "TEST DATA after")):
                for key, value in (("label", label), ("scene", "synthetic-scene"),
                                   ("device", "synthetic-device"), ("layout", "synthetic-layout")):
                    args += [f"--{prefix}{key}", value]
            code, out, err = self.invoke(args)
            self.assertEqual(code, 0, err)
            comparison = json.loads(out)["comparison"]
            self.assertEqual(comparison["delta_after_minus_before"]["p50_ms"], -10)
            self.assertEqual(comparison["delta_after_minus_before"]["slow_frame_fraction"], -1)
            self.assertEqual(comparison["metadata_mismatches"], [])
            args[args.index("--compare-layout") + 1] = "different synthetic layout"
            report = json.loads(self.invoke(args)[1])
            self.assertEqual(report["comparison"]["metadata_mismatches"], ["layout"])
            self.assertTrue(report["comparison"]["warnings"])
            after.write_text("", encoding="utf-8")
            code, out, _ = self.invoke(args)
            self.assertEqual(code, 1)
            self.assertIsNone(json.loads(out)["comparison"]["delta_after_minus_before"]["p95_ms"])

    def test_orphan_comparison_metadata_and_bad_budget_rejected(self):
        self.assertEqual(self.invoke(["TEST-DATA.txt", "--compare-label", "orphan"])[0], 2)
        for value in ("0", "nan", "inf", "-1"):
            self.assertEqual(self.invoke(["TEST-DATA.txt", "--budget-hz", value])[0], 2)


if __name__ == "__main__":
    unittest.main()
