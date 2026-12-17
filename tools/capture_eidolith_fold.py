#!/usr/bin/env python3
"""Opt-in same-device A/B capture for a Pixel 10 Pro Fold. No installs or app-data commands."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import time

from analyze_frame_evidence import parse_trace
from compare_eidolith_frame_runs import (
    HEX40, HEX64, IDENTITY, MAX_TRACE_BYTES, MIN_INTERVALS, PROCEDURE, compare,
    fields, require,
)

BASE = "com.shamelessabyss.vesperwake"
CANDIDATE = re.compile(re.escape(BASE) + r"\.preview\.[a-z][a-z0-9_]{0,31}\Z")
SERIAL = re.compile(r"[A-Za-z0-9_-]{1,80}\Z")  # deliberately excludes Wi-Fi/emulators below
MODEL = "Pixel 10 Pro Fold"
SEQUENCE = ("baseline", "candidate", "candidate", "baseline") * 2


def digest(raw):
    return hashlib.sha256(raw).hexdigest()


def read_json(path):
    with path.open("rb") as f:
        raw = f.read(65537)
    require(len(raw) <= 65536, "Configuration/evidence JSON larger than 64 KiB")
    return json.loads(raw)


def write_json(path, value):
    with path.open("x", encoding="utf-8") as handle:
        json.dump(value, handle, indent=2, sort_keys=True)
        handle.write("\n")


def config(path):
    plan = read_json(path)
    fields(plan, "baseline candidate procedure", "plan")
    for lane in ("baseline", "candidate"):
        item = plan[lane]
        fields(item, IDENTITY + " package window", lane)
        require(item["package"] == BASE if lane == "baseline"
                else bool(CANDIDATE.fullmatch(item["package"])), "Wrong package for " + lane)
        require(bool(HEX40.fullmatch(item["source_commit"])), "Invalid source commit")
        require(bool(HEX64.fullmatch(item["apk_sha256"])), "Invalid APK hash")
        require(item["renderer"] == "canvas",
                "This HWUI capture only applies to Android Canvas; use Vulkan presentation evidence separately")
        require(re.fullmatch(re.escape(item["package"]) + r"/[A-Za-z0-9_.$]+", item["window"]),
                "Select the exact gameplay activity window, including package")
    require(plan["baseline"]["apk_sha256"] != plan["candidate"]["apk_sha256"],
            "Baseline and candidate APK hashes must differ")
    p = plan["procedure"]
    fields(p, PROCEDURE, "procedure")
    require(p["device_model"] == MODEL and p["device_class"] == "physical",
            "This capture is reserved for physical Pixel 10 Pro Fold hardware")
    require(p["capture_lifecycle"] == "warmup-reset-sample", "Invalid capture lifecycle")
    require(bool(HEX64.fullmatch(p["workload_sha256"])), "Invalid workload hash")
    for name in ("build_fingerprint", "scene"):
        require(isinstance(p[name], str) and 0 < len(p[name].strip()) <= 256, "Missing " + name)
    for name, lo, hi in (("warmup_seconds", 2, 600), ("capture_seconds", 5, 30),
                         ("refresh_hz", 24, 500), ("density_dpi", 70, 2000),
                         ("render_height_px", 100, 16000), ("render_width_px", 100, 16000)):
        require(type(p[name]) is int and lo <= p[name] <= hi, "Invalid " + name)
    return plan


def adb(serial, *args):
    result = subprocess.run(["adb", "-s", serial, *args], stdout=subprocess.PIPE,
                            stderr=subprocess.DEVNULL, timeout=30, check=False)
    require(result.returncode == 0, "adb command failed: " + " ".join(args[:3]))
    require(len(result.stdout) <= MAX_TRACE_BYTES, "Excessive adb response")
    return result.stdout.decode("utf-8", errors="strict").strip()


def hardware(run, p):
    def prop(name):
        return run("shell", "getprop", name)
    require(run("get-state") == "device", "Selected ADB target is not online and authorized")
    require(prop("ro.kernel.qemu") in ("", "0") and prop("ro.boot.qemu") in ("", "0"),
            "Emulator target refused")
    fingerprint = prop("ro.build.fingerprint")
    require(prop("ro.product.model") == MODEL and prop("ro.product.manufacturer") == "Google"
            and fingerprint == p["build_fingerprint"]
            and fingerprint.startswith("google/rango/rango:")
            and "arm64-v8a" in prop("ro.product.cpu.abilist").split(","),
            "Hardware/OS fingerprint does not match the physical Fold capture plan")
    display = run("shell", "cmd", "display", "get-displays")
    primary = re.findall(r"(?m)^\s*Display id 0: (DisplayInfo\{[^\n]*)$", display)
    require(len(primary) == 1, "Cannot identify a single default Android display")
    line = primary[0]
    real = re.search(r", real (\d+) x (\d+),", line)
    density = re.search(r", density (\d+) ", line)
    refresh = re.search(r", renderFrameRate ([0-9.]+),", line)
    require(", type INTERNAL," in line and ", state ON," in line and real and density
            and tuple(map(int, real.groups())) == (p["render_width_px"], p["render_height_px"])
            and int(density[1]) == p["density_dpi"],
            "Active internal display size/orientation/density differs from planned fullscreen layout")
    require(refresh and abs(float(refresh[1]) - p["refresh_hz"]) < 0.15,
            "Cannot establish the planned active display refresh rate; no capture")


def require_apk(run, lane, item):
    package = item["package"]
    paths = run("shell", "pm", "path", package)
    m = re.fullmatch(r"package:(/data/app/[A-Za-z0-9_./~=+-]+/base\.apk)", paths)
    require(m and ".." not in m.group(1).split("/"), "Expected one installed standalone base.apk")
    output = run("shell", "toybox", "sha256sum", m.group(1)).split()
    require(len(output) == 2 and output[1] == m.group(1) and output[0] == item["apk_sha256"],
            lane + " installed APK does not match the planned artifact")
    if lane == "baseline":
        package_info = run("shell", "dumpsys", "package", package)
        require(re.search(r"(?m)^\s*versionName=0\.0\.2\s*$", package_info)
                and re.search(r"(?m)^\s*versionCode=2(?:\s|$)", package_info),
                "Baseline must be Vesperwake v0.0.2")


def foreground(run, item):
    window = item["window"]
    # Android dumps the current focus, including the full component in this field.
    focus = re.findall(r"(?m)^\s*mCurrentFocus=Window\{[^\n]*?\s([^\s}]+)\}",
                       run("shell", "dumpsys", "window", "windows"))
    def full_component(name):
        package, _, activity = name.partition("/")
        return package + "/" + (package + activity if activity.startswith(".") else activity)
    require(len(focus) == 1 and full_component(focus[0]) == full_component(window),
            "Expected exact foreground gameplay window")
    pid = run("shell", "pidof", item["package"])
    require(re.fullmatch(r"[1-9][0-9]{0,9}", pid), "Expected exactly one live app process")
    return pid


def take(run, lane, plan, sleep=time.sleep):
    item, p = plan[lane], plan["procedure"]
    hardware(run, p)
    require_apk(run, lane, item)
    pid = foreground(run, item)
    sleep(p["warmup_seconds"])
    hardware(run, p)
    require(foreground(run, item) == pid, "Gameplay process changed during warm-up")
    def epoch(body):
        matches = re.findall(r"(?m)^\s*Stats since: ([1-9][0-9]*)ns\s*$", body)
        require(matches, "HWUI statistics epoch unavailable")
        return int(matches[0])
    previous = epoch(run("shell", "dumpsys", "gfxinfo", item["package"]))
    run("shell", "dumpsys", "gfxinfo", item["package"], "reset")
    sleep(p["capture_seconds"])
    trace = run("shell", "dumpsys", "gfxinfo", item["package"], "framestats")
    require(re.search(r"\*\* Graphics info for pid " + pid + r" \[", trace),
            "Trace does not belong to the selected process")
    require(epoch(trace) > previous, "HWUI statistics did not reset; stale samples refused")
    require(foreground(run, item) == pid, "Gameplay process changed or lost focus")
    hardware(run, p)
    result = parse_trace(trace, p["refresh_hz"], item["window"])
    counts, timing = result["parse"], result["metrics"]
    require(len(result["windows"]) == 1 and counts["invalid_headers"] == 0 and
            counts["structural_issues"]["unterminated_profile_sections"] == 0 and
            timing["sample_count"] >= MIN_INTERVALS and
            counts["excluded_row_count"] <= timing["sample_count"] // 10,
            "Insufficient valid HWUI samples or unsupported trace; no comparison claim")
    # Retain only the exact gameplay window's PROFILEDATA. Raw dumps can contain
    # unrelated titles/diagnostics; preserve the selected section verbatim.
    output = []
    current, in_section, keep = "", False, False
    for line in trace.splitlines():
        if line.strip() == "---PROFILEDATA---":
            if not in_section:
                keep = current == item["window"]
                if keep:
                    output.append("Window: " + current)
            in_section = not in_section
            if keep:
                output.append(line)
        elif in_section and keep:
            output.append(line)
        elif not in_section and line.strip().startswith("Window:"):
            current = line.strip().split(":", 1)[1].strip()
        elif not in_section and line.startswith("** Graphics info for pid "):
            current = ""
    return ("\n".join(output) + "\n").encode("utf-8")


def next_slot(folder, plan_hash, serial=None):
    records = []
    for i, lane in enumerate(SEQUENCE, 1):
        path = folder / f"{i:02}.json"
        trace = folder / f"{i:02}.txt"
        if not path.exists():
            require(not any((folder / f"{j:02}.{ext}").exists()
                            for j in range(i, 9) for ext in ("json", "txt")),
                    "Capture queue has an incomplete/gapped slot; preserve and inspect files")
            return i, records
        record = read_json(path)
        require(record["plan_sha256"] == plan_hash and record["lane"] == lane,
                "Existing slot belongs to a different immutable plan/lane")
        require(trace.is_file() and trace.stat().st_size <= MAX_TRACE_BYTES and
                digest(trace.read_bytes()) == record["run"]["sha256"],
                "Existing slot trace has been lost or altered")
        require(not records or record["device_run_id"] == records[0]["device_run_id"],
                "All eight slots must come from one device session")
        if serial is not None:
            require(digest((plan_hash + ":" + serial).encode()) == record["device_run_id"],
                    "Selected serial differs from earlier slots")
        records.append(record)
    return 9, records


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("operation", choices=("plan", "capture", "assemble"))
    parser.add_argument("--plan", type=Path, required=True)
    parser.add_argument("--workload", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--serial")
    parser.add_argument("--confirm-hwui-reset", action="store_true")
    args = parser.parse_args()
    try:
        plan = config(args.plan)
        require(args.workload.is_file() and args.workload.stat().st_size <= 1024 * 1024 and
                digest(args.workload.read_bytes()) == plan["procedure"]["workload_sha256"],
                "Local workload instructions do not match the pinned plan")
        plan_hash = digest(json.dumps(plan, sort_keys=True).encode())
        pos, records = next_slot(args.out, plan_hash, args.serial)
        if args.operation == "plan":
            print("AB/BA pairs:", ", ".join(SEQUENCE))
            print("Next:", SEQUENCE[pos-1] if pos <= 8 else "assemble")
        elif args.operation == "capture":
            require(pos <= 8, "All eight slots are complete")
            require(args.confirm_hwui_reset, "Explicit --confirm-hwui-reset required")
            require(args.serial and SERIAL.fullmatch(args.serial)
                    and not args.serial.lower().startswith("emulator"), "Select a physical USB serial")
            lane = SEQUENCE[pos - 1]
            print(f"Slot {pos}/8: {lane}. Follow the pinned workload now.", flush=True)
            raw = take(lambda *a: adb(args.serial, *a), lane, plan)
            args.out.mkdir(parents=True, exist_ok=True)
            filename = f"{pos:02}.txt"
            with (args.out / filename).open("xb") as handle:
                handle.write(raw)
            write_json(args.out / f"{pos:02}.json", {"lane": lane, "plan_sha256": plan_hash,
                       "device_run_id": digest((plan_hash + ":" + args.serial).encode()),
                       "run": {"pair": str((pos + 1) // 2), "order": (pos - 1) % 2 + 1,
                               "path": filename, "sha256": digest(raw),
                               "window": plan[lane]["window"]}})
        else:
            require(pos == 9, "Capture all four pairs before assembly")
            def manifest(lane):
                return {"schema_version": 1, "identity": {k: plan[lane][k] for k in IDENTITY.split()},
                        "procedure": plan["procedure"],
                        "runs": [r["run"] for r in records if r["lane"] == lane]}
            for lane in ("baseline", "candidate"):
                write_json(args.out / (lane + ".json"), manifest(lane))
            write_json(args.out / "comparison.json", compare(args.out / "baseline.json",
                                                            args.out / "candidate.json"))
    except (ValueError, OSError, KeyError, TypeError, OverflowError, subprocess.TimeoutExpired) as e:
        parser.exit(2, f"capture failed: {e}\n")


if __name__ == "__main__":
    main()
