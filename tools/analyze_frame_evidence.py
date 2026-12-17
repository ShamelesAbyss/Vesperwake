#!/usr/bin/env python3
"""Analyze captured Android HWUI framestats; never contact a device or infer FPS."""
import argparse
import csv
import hashlib
import json
import math
from pathlib import Path
import re
import sys

MARKER = "---PROFILEDATA---"
REQUIRED = {"Flags", "IntendedVsync", "FrameCompleted"}
INTEGER = re.compile(r"[+-]?[0-9]+\Z")
LONG_MAX = (1 << 63) - 1
REASONS = (
    "missing_valid_header", "malformed_csv", "wrong_column_count",
    "non_integer_value", "flagged", "pending_or_sentinel_timestamp",
    "non_positive_timestamp", "completion_not_after_intended_vsync",
)
METHODS = {
    "interval": "(FrameCompleted - IntendedVsync) / 1000000, in milliseconds",
    "percentiles": "empirical nearest rank: sorted sample at ceil(p * n), 1-indexed",
    "slow_fraction": "count(interval_ms > 1000 / budget_hz) / accepted_rows; equality is not slow",
    "duplicates": "first valid row per (window identity, IntendedVsync, FrameCompleted); distinct windows retained",
    "unknown_windows": "each unnamed PROFILEDATA section has an independent identity",
    "one_percent_low_fps": "not calculated: completion intervals do not establish presented-frame cadence",
}


def csv_fields(line):
    """Android versions may emit one terminal comma; internal empty cells stay."""
    fields = [field.strip() for field in next(csv.reader([line], strict=True))]
    if fields and fields[-1] == "":
        fields.pop()
    return fields


def metrics(durations_ns, budget_hz=60.0):
    if not math.isfinite(budget_hz) or budget_hz <= 0:
        raise ValueError("budget Hz must be positive and finite")
    budget_ms = 1000.0 / budget_hz
    if not math.isfinite(budget_ms) or budget_ms <= 0:
        raise ValueError("budget Hz produces an unrepresentable millisecond budget")
    ordered = sorted(durations_ns)
    n = len(ordered)
    result = {"sample_count": n, "p50_ms": None, "p95_ms": None, "p99_ms": None,
              "slow_frame_count": None, "slow_frame_fraction": None,
              "one_percent_low_fps": None}
    if n:
        for percentile in (50, 95, 99):
            # Integer arithmetic avoids rounding ceil(p*n) near rank boundaries.
            rank = (percentile * n + 99) // 100
            result[f"p{percentile}_ms"] = ordered[rank - 1] / 1000000.0
        # Cross-multiply in ns to avoid rounding each sample to milliseconds.
        slow = sum(duration * budget_hz > 1000000000.0 for duration in ordered)
        result.update(slow_frame_count=slow, slow_frame_fraction=slow / n)
    return result


def parse_trace(text, budget_hz=60.0, window_filter=None):
    """Parse paired PROFILEDATA blocks and return counts plus accepted intervals.

    Rejection reasons are mutually exclusive, in REASONS order (except CSV
    errors precede the missing-header check). Counts cover all windows, including
    malformed rows outside an optional exact window filter.
    """
    counts = {"profile_sections": 0, "valid_headers": 0, "invalid_headers": 0,
              "candidate_rows": 0, "accepted_rows": 0, "duplicate_rows": 0,
              "cross_window_same_timing_rows": 0, "skipped_window_rows": 0,
              "excluded_rows": dict.fromkeys(REASONS, 0),
              "structural_issues": {"unterminated_profile_sections": 0}}
    active = False
    current_window = None
    section_window = None
    identity = None
    header = None
    seen = set()
    timing_windows = {}
    groups = {}
    durations = []
    for line in text.splitlines():
        line = line.strip()
        if line == MARKER:
            active = not active
            header = None
            if active:
                counts["profile_sections"] += 1
                section_window = current_window
                identity = (("window", current_window) if current_window is not None
                            else ("section", counts["profile_sections"]))
                if window_filter is None or section_window == window_filter:
                    groups.setdefault(identity, {"window": section_window, "sections": [], "durations": []})
                    groups[identity]["sections"].append(counts["profile_sections"])
            continue
        if not active:
            if line.startswith("Window:"):
                current_window = line[len("Window:"):].strip() or None
            # Concatenated dumps must not inherit the last window from a prior dump.
            elif line.startswith("** Graphics info for pid "):
                current_window = None
            continue
        if not line:
            continue
        try:
            fields = csv_fields(line)
        except csv.Error:
            counts["candidate_rows"] += 1
            counts["excluded_rows"]["malformed_csv"] += 1
            continue
        # A known field identifies a header even when its required columns are missing.
        if any(field in REQUIRED for field in fields):
            if REQUIRED.issubset(fields) and len(fields) == len(set(fields)):
                header = fields
                counts["valid_headers"] += 1
            else:
                header = None
                counts["invalid_headers"] += 1
            continue
        counts["candidate_rows"] += 1
        reason = None
        if header is None:
            reason = "missing_valid_header"
        elif len(fields) != len(header):
            reason = "wrong_column_count"
        elif not all(INTEGER.fullmatch(field) for field in fields):
            reason = "non_integer_value"
        else:
            try:
                values = dict(zip(header, map(int, fields)))
            except ValueError:  # Includes Python's safety limit for enormous integer tokens.
                reason = "non_integer_value"
            else:
                intended = values["IntendedVsync"]
                completed = values["FrameCompleted"]
                if values["Flags"] != 0:
                    reason = "flagged"
                elif intended >= LONG_MAX or completed >= LONG_MAX:
                    reason = "pending_or_sentinel_timestamp"
                elif intended <= 0 or completed <= 0:
                    reason = "non_positive_timestamp"
                elif completed <= intended:
                    reason = "completion_not_after_intended_vsync"
        if reason:
            counts["excluded_rows"][reason] += 1
            continue
        key = (identity, intended, completed)
        if key in seen:
            counts["duplicate_rows"] += 1
            continue
        seen.add(key)
        timing = (intended, completed)
        prior_windows = timing_windows.setdefault(timing, set())
        if prior_windows and identity not in prior_windows:
            counts["cross_window_same_timing_rows"] += 1
        prior_windows.add(identity)
        if window_filter is not None and section_window != window_filter:
            counts["skipped_window_rows"] += 1
            continue
        duration = completed - intended
        durations.append(duration)
        groups[identity]["durations"].append(duration)
        counts["accepted_rows"] += 1
    if active:
        counts["structural_issues"]["unterminated_profile_sections"] += 1
    counts["excluded_row_count"] = sum(counts["excluded_rows"].values())
    warnings = []
    if not durations:
        warnings.append("No valid selected completion intervals; timing metrics are null.")
    if len(groups) > 1:
        warnings.append("Multiple window identities pooled; prefer --window for a single render window.")
    if any(key[0] == "section" for key in groups):
        warnings.append("Unnamed sections have distinct identities; cross-section duplicates cannot be established.")
    if counts["excluded_row_count"] or counts["invalid_headers"]:
        warnings.append("Rejected rows or headers are present; inspect parse counts before comparing.")
    if counts["structural_issues"]["unterminated_profile_sections"]:
        warnings.append("Unterminated PROFILEDATA section; complete valid rows were retained.")
    windows = []
    for group in groups.values():
        windows.append({"window": group["window"], "sections": group["sections"],
                        "metrics": metrics(group["durations"], budget_hz)})
    return {"parse": counts, "metrics": metrics(durations, budget_hz),
            "windows": windows, "warnings": warnings}


def analyze_file(path, metadata, budget_hz=60.0, window_filter=None):
    raw = path.read_bytes()
    result = parse_trace(raw.decode("utf-8-sig"), budget_hz, window_filter)
    result.update(input=str(path.resolve()), sha256=hashlib.sha256(raw).hexdigest(),
                  metadata=metadata, window_filter=window_filter)
    if any(not metadata.get(field) for field in ("label", "scene", "device", "layout")):
        result["warnings"].append("Capture metadata is incomplete; add label, scene, device and layout.")
    return result


def comparison(before, after):
    mismatches = [field for field in ("scene", "device", "layout")
                  if before["metadata"][field] != after["metadata"][field]]
    deltas = {}
    for field in ("p50_ms", "p95_ms", "p99_ms", "slow_frame_fraction"):
        a, b = before["metrics"][field], after["metrics"][field]
        deltas[field] = None if a is None or b is None else b - a
    return {"before_label": before["metadata"]["label"],
            "after_label": after["metadata"]["label"],
            "delta_after_minus_before": deltas, "metadata_mismatches": mismatches,
            "warnings": (["Scene, device or layout differs; deltas are descriptive, not a matched comparison."]
                         if mismatches else []),
            "interpretation": "Descriptive deltas only; no significance test, performance gate or causal claim."}


def console_summary(report):
    lines = []
    for trace in report["traces"]:
        m, c = trace["metrics"], trace["parse"]
        label = trace["metadata"]["label"] or Path(trace["input"]).name
        timing = ("no valid intervals" if not m["sample_count"] else
                  f"p50/p95/p99={m['p50_ms']:.3f}/{m['p95_ms']:.3f}/{m['p99_ms']:.3f} ms; "
                  f"slow={m['slow_frame_count']}/{m['sample_count']} ({m['slow_frame_fraction']:.2%})")
        lines.append(f"{label}: n={m['sample_count']}; {timing}; "
                     f"excluded={c['excluded_row_count']}, duplicates={c['duplicate_rows']}, "
                     f"window-skipped={c['skipped_window_rows']}")
        lines.extend(f"  warning: {warning}" for warning in trace["warnings"])
    if "comparison" in report:
        delta = report["comparison"]["delta_after_minus_before"]
        fmt = lambda value: "null" if value is None else f"{value:+.3f}"
        lines.append("after - before: " + ", ".join(f"{field}={fmt(value)}" for field, value in delta.items()))
        lines.extend(f"  warning: {warning}" for warning in report["comparison"]["warnings"])
    lines.append(f"HWUI completion intervals; budget={report['budget_hz']:g} Hz "
                 f"({report['budget_ms']:.6f} ms). Not GPU/presentation timing or FPS.")
    return "\n".join(lines)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("trace", type=Path, help="raw dumpsys gfxinfo framestats text")
    parser.add_argument("--compare", type=Path, help="second trace; positional trace is before")
    parser.add_argument("--budget-hz", type=float, default=60.0, help="slow-interval budget frequency (default: 60)")
    parser.add_argument("--window", help="exact text after Window: to select (both traces)")
    parser.add_argument("--json", type=Path, metavar="PATH", help="new JSON file, or - for stdout")
    for prefix in ("", "compare-"):
        for field in ("label", "scene", "device", "layout"):
            parser.add_argument(f"--{prefix}{field}")
    args = parser.parse_args(argv)
    before_meta = {field: getattr(args, field) for field in ("label", "scene", "device", "layout")}
    after_meta = {field: getattr(args, "compare_" + field) for field in before_meta}
    if args.compare:
        if not all(value and value.strip() for value in [*before_meta.values(), *after_meta.values()]):
            parser.error("comparison requires explicit --label/scene/device/layout and --compare-label/scene/device/layout")
        if before_meta["label"] == after_meta["label"]:
            parser.error("comparison labels must be distinct")
    elif any(value is not None for value in after_meta.values()):
        parser.error("--compare-* metadata requires --compare")
    try:
        metrics([], args.budget_hz)  # Validate even an empty or missing trace.
        traces = [analyze_file(args.trace, before_meta, args.budget_hz, args.window)]
        if args.compare:
            traces.append(analyze_file(args.compare, after_meta, args.budget_hz, args.window))
        report = {"schema_version": 1, "budget_hz": args.budget_hz,
                  "budget_ms": 1000.0 / args.budget_hz, "methods": METHODS, "traces": traces}
        if args.compare:
            report["comparison"] = comparison(*traces)
        record = json.dumps(report, indent=2, sort_keys=True, allow_nan=False) + "\n"
        if args.json and str(args.json) == "-":
            sys.stdout.write(record)
        else:
            if args.json:
                # Never overwrite a trace or another existing artifact, including symlinks.
                with args.json.open("x", encoding="utf-8") as output:
                    output.write(record)
            print(console_summary(report))
        return 0 if all(trace["metrics"]["sample_count"] for trace in traces) else 1
    except (OSError, ValueError) as error:
        parser.exit(2, f"Frame evidence error: {error}\n")


if __name__ == "__main__":
    sys.exit(main())
