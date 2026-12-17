#!/usr/bin/env python3
"""Compare repeated, counterbalanced EIDOLITH Android HWUI capture pairs.

Inputs are strict JSON manifests attached to raw "dumpsys gfxinfo ... framestats"
traces. Run with four or more independent A/B and B/A pairs collected on the
same device in a fixed workload. Reset the history immediately before each
sample, repeat the same initial world/input script, and record the exact
refresh rate, layout, and Android fingerprint. Use this tool for Android
HWUI completion intervals only, not Vulkan GPU/present times or physical FPS.

    python tools/compare_eidolith_frame_runs.py baseline.json candidate.json

A manifest's top-level properties are {schema_version:1, identity, procedure,
runs}. Identity is {source_commit, apk_sha256, renderer}. Procedure exactly
matches across both sides and has {device_class, device_model, build_fingerprint,
render_width_px, render_height_px, density_dpi, refresh_hz, scene, workload_sha256,
capture_seconds, capture_lifecycle, warmup_seconds}. The capture_lifecycle
value is "warmup-reset-sample": warm up the scene, reset Android framestats,
then record the selected fixed sampling window with identical scene input.
Runs have {pair, order, path, sha256, window}; order 1 or 2 within each pair,
path is relative to that manifest and window is the exact Android window name.
Sample outputs never claim FPS, significance, speedup, or an automatic pass.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import statistics
import sys

from analyze_frame_evidence import parse_trace

HEX64 = re.compile(r"[0-9a-f]{64}\Z")
HEX40 = re.compile(r"[0-9a-f]{40}\Z")
PAIR = re.compile(r"[A-Za-z0-9._-]{1,64}\Z")
MAX_TRACE_BYTES = 16 * 1024 * 1024
MAX_MANIFEST_BYTES = 1024 * 1024
MIN_INTERVALS = 80
METRICS = ("p50_ms", "p95_ms", "p99_ms", "slow_frame_fraction")
IDENTITY = "source_commit apk_sha256 renderer"
PROCEDURE = ("device_class device_model build_fingerprint render_width_px render_height_px "
             "density_dpi refresh_hz scene workload_sha256 capture_seconds "
             "capture_lifecycle warmup_seconds")
RUN = "pair order path sha256 window"


def require(ok, message):
    if not ok:
        raise ValueError(message)


def fields(value, expected, label):
    require(isinstance(value, dict) and value.keys() == set(expected.split()),
            f"{label} fields must be exactly: {expected}")


def no_duplicates(items):
    result = {}
    for key, value in items:
        require(key not in result, f"Duplicate JSON field: {key}")
        result[key] = value
    return result


def positive_int(value, low, high):
    return type(value) is int and low <= value <= high


def bounded_file(path, maximum):
    require(path.is_file(), f"{path.name}: expected a regular file")
    with path.open("rb") as stream:
        raw = stream.read(maximum + 1)
    require(0 < len(raw) <= maximum, f"{path.name}: file outside allowed bounds")
    return raw


def load(path):
    raw = bounded_file(path, MAX_MANIFEST_BYTES)
    value = json.loads(raw, object_pairs_hook=no_duplicates)
    fields(value, "schema_version identity procedure runs", path.name)
    require(positive_int(value["schema_version"], 1, 1), "Unsupported manifest schema")
    identity, procedure = value["identity"], value["procedure"]
    fields(identity, IDENTITY, "identity")
    fields(procedure, PROCEDURE, "procedure")
    for key, pattern, record in (
        ("source_commit", HEX40, identity), ("apk_sha256", HEX64, identity),
        ("workload_sha256", HEX64, procedure),
    ):
        require(isinstance(record[key], str) and pattern.fullmatch(record[key]),
                f"Invalid {key}")
    require(identity["renderer"] in ("canvas", "vulkan"), "Unknown renderer")
    require(procedure["device_class"] in ("physical", "emulator"), "Unknown device class")
    for key in ("device_model", "build_fingerprint", "scene"):
        require(isinstance(procedure[key], str) and 0 < len(procedure[key].strip()) <= 256,
                f"Missing {key}")
    for key, low, high in (
        ("render_width_px", 100, 16000), ("render_height_px", 100, 16000),
        ("density_dpi", 70, 2000), ("refresh_hz", 24, 500),
        ("capture_seconds", 5, 600), ("warmup_seconds", 2, 600),
    ):
        require(positive_int(procedure[key], low, high), f"Invalid {key}")
    require(procedure["capture_lifecycle"] == "warmup-reset-sample",
            "Capture must specify a fixed warmed scene and freshly reset HWUI history")
    # Reject obvious mislabeled CI traces. This is not hardware attestation.
    if procedure["device_class"] == "physical":
        device = (procedure["device_model"] + " " + procedure["build_fingerprint"]).lower()
        require(not any(token in device for token in (
            "swiftshader", "goldfish", "ranchu", "sdk_phone", "emulator", "sdk_gphone",
            "sdk built for",
        )), "An emulator capture cannot be declared physical")
    runs = value["runs"]
    require(isinstance(runs, list) and 4 <= len(runs) <= 64, "Four to 64 independent pairs required")
    pairs = {}
    folder = path.parent.resolve()
    for run in runs:
        fields(run, RUN, "run")
        for key, pattern in (("pair", PAIR), ("sha256", HEX64)):
            require(isinstance(run[key], str) and pattern.fullmatch(run[key]), f"Invalid {key}")
        require(positive_int(run["order"], 1, 2), "Run order must be 1 or 2")
        require(isinstance(run["window"], str) and run["window"].strip(), "Exact window required")
        require(isinstance(run["path"], str) and 0 < len(run["path"]) <= 240, "Relative path required")
        trace = Path(run["path"])
        require(not trace.is_absolute() and ".." not in trace.parts, "Trace must be within manifest folder")
        resolved = (folder / trace).resolve()
        require(resolved.is_relative_to(folder), "Trace resolves outside manifest folder")
        require(run["pair"] not in pairs, f"Duplicate pair: {run['pair']}")
        pairs[run["pair"]] = (run, resolved)
    return identity, procedure, pairs, hashlib.sha256(raw).hexdigest()


def compare(baseline, candidate):
    old, procedure, a, old_manifest_hash = load(baseline)
    new, other, b, new_manifest_hash = load(candidate)
    mismatches = [key for key in PROCEDURE.split() if procedure[key] != other[key]]
    require(not mismatches, "Unmatched procedure; refusing deltas: " + ", ".join(mismatches))
    require(old["apk_sha256"] != new["apk_sha256"], "Need two distinct APK identities")
    require(a.keys() == b.keys(), "Before/after pair identifiers must match exactly")
    orders = [a[key][0]["order"] for key in a]
    require(abs(orders.count(1) - orders.count(2)) <= 1, "Capture orders are not counterbalanced")
    known_hashes = set()
    observations = []
    for name in sorted(a):
        ra, pa = a[name]
        rb, pb = b[name]
        require(ra["order"] != rb["order"], f"{name}: matching runs must differ in order")
        sides = []
        for run, trace in ((ra, pa), (rb, pb)):
            raw = bounded_file(trace, MAX_TRACE_BYTES)
            digest = hashlib.sha256(raw).hexdigest()
            require(digest == run["sha256"], f"{name}: trace SHA-256 mismatch")
            require(digest not in known_hashes, f"{name}: identical trace cannot represent independent work")
            known_hashes.add(digest)
            parsed = parse_trace(raw.decode("utf-8-sig"), procedure["refresh_hz"], run["window"])
            counts, timing = parsed["parse"], parsed["metrics"]
            require(len(parsed["windows"]) == 1 and counts["invalid_headers"] == 0 and
                    counts["structural_issues"]["unterminated_profile_sections"] == 0,
                    f"{name}: selected window or trace structure was invalid")
            require(timing["sample_count"] >= MIN_INTERVALS,
                    f"{name}: fewer than {MIN_INTERVALS} usable intervals")
            require(counts["excluded_row_count"] <= timing["sample_count"] // 10,
                    f"{name}: more than 10% rejected rows relative to accepted count")
            sides.append({"order":run["order"], "trace_sha256":digest, "window":run["window"],
                          "accepted":timing["sample_count"], "rejected":counts["excluded_row_count"],
                          "duplicates":counts["duplicate_rows"],
                          "metrics":{key:timing[key] for key in METRICS}})
        deltas = {key:sides[1]["metrics"][key]-sides[0]["metrics"][key] for key in METRICS}
        observations.append({"pair":name, "baseline":sides[0], "candidate":sides[1],
                             "candidate_minus_baseline":deltas})
    summary = {}
    for metric in METRICS:
        values = [record["candidate_minus_baseline"][metric] for record in observations]
        summary[metric] = {"median_paired_delta":statistics.median(values),
                           "min":min(values),"max":max(values),
                           "candidate_lower_pairs":sum(v<0 for v in values),
                           "candidate_equal_pairs":sum(v==0 for v in values),
                           "candidate_higher_pairs":sum(v>0 for v in values)}
    return {"schema_version":1, "measurement":"Android HWUI completion interval; not presented FPS or GPU duration",
            "comparison":"Descriptive repeated-pair deltas; no significance test or automated performance pass",
            "device_class":procedure["device_class"], "procedure":procedure,
            "baseline":old, "candidate":new, "pair_count":len(a),
            "manifest_sha256":{"baseline":old_manifest_hash,"candidate":new_manifest_hash},
            "paired_summary":summary,"pairs":observations}


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("baseline", type=Path)
    parser.add_argument("candidate", type=Path)
    args = parser.parse_args()
    try:
        report = compare(args.baseline, args.candidate)
        print(json.dumps(report, indent=2, sort_keys=True, allow_nan=False))
    except (ValueError, OSError) as error:
        parser.exit(2, f"Frame comparison rejected: {error}\n")


if __name__ == "__main__":
    main()
