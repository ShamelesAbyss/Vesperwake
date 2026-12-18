#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Classify two independent hosted instrumentation runs without inferring GPU support."""
import argparse
import json
import re
from pathlib import Path

MARKERS = {
    "import": (
        "EIDOLITH_ANDROID_AHB_PASS: 63 exact imported pixels after producer retirement; original WSI observed",
        "EIDOLITH_ANDROID_AHB_UNSUPPORTED: original WSI observed", "-1"),
    "export": (
        "EIDOLITH_ANDROID_AHB_EXPORT_PASS: 63 exact Vulkan-exported pixels after producer retirement; original WSI observed",
        "EIDOLITH_ANDROID_AHB_EXPORT_UNSUPPORTED: original WSI observed", "0"),
}


def classify(route, output, adb_exit):
    passing, unsupported, unsupported_code = MARKERS[route]
    lines = output.splitlines()
    codes = [m.group(1) for line in lines
             if (m := re.fullmatch(r"INSTRUMENTATION_CODE: (-?\d+)", line))]
    markers = [line for line in lines if line.startswith(("EIDOLITH_ANDROID_AHB_", "EIDOLITH_ANDROID_TERRAIN_COPY_"))]
    if adb_exit or len(codes) != 1 or len(markers) != 1:
        return "failed"
    if markers == [passing] and codes == ["-1"]:
        return "pass"
    if markers == [unsupported] and codes == [unsupported_code]:
        return "unsupported"
    return "failed"


TERRAIN = "EIDOLITH_ANDROID_AHB_EXPORT_TERRAIN_"
TERRAIN_PASS = TERRAIN + (
    "PASS: 442368 exact premultiplied RGBA bytes; "
    "1 cold atlas upload, 2 warm reuses after producer retirement; original WSI observed")
TERRAIN_UNSUPPORTED = TERRAIN + "UNSUPPORTED; original WSI observed"


def classify_terrain(output, adb_exit):
    """A combined PASS is insufficient: the three completed jobs must each match."""
    lines = output.splitlines()
    codes = [m.group(1) for line in lines
             if (m := re.fullmatch(r"INSTRUMENTATION_CODE: (-?\d+)", line))]
    evidence = [line for line in lines if line.startswith(("EIDOLITH_ANDROID_AHB_", "EIDOLITH_ANDROID_TERRAIN_COPY_"))]
    phase_prefixes = {label: TERRAIN + label.upper() + ":" for label in ("cold", "warm_1", "warm_2")}
    expected_phases = [f"{prefix} 147456 exact bytes" for prefix in phase_prefixes.values()]
    if adb_exit or len(codes) != 1:
        return {"state": "failed", **dict.fromkeys(phase_prefixes, "unverified")}
    if codes == ["0"] and evidence == [TERRAIN_UNSUPPORTED]:
        return {"state": "unsupported", **dict.fromkeys(phase_prefixes, "unverified")}
    if codes == ["-1"] and evidence == [*expected_phases, TERRAIN_PASS]:
        return {"state": "pass", **dict.fromkeys(phase_prefixes, "pass")}
    return {"state": "failed", **dict.fromkeys(phase_prefixes, "unverified")}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("directory", type=Path)
    p.add_argument("commit")
    p.add_argument("app_sha256")
    p.add_argument("test_sha256")
    p.add_argument("import_exit", type=int)
    p.add_argument("export_exit", type=int)
    p.add_argument("--terrain-exit", type=int)
    args = p.parse_args()
    if not re.fullmatch("[0-9a-f]{40}", args.commit) or any(
        not re.fullmatch("[0-9a-f]{64}", value) for value in (args.app_sha256, args.test_sha256)
    ):
        p.error("invalid source or APK identity")
    states = {}
    for route in MARKERS:
        code = getattr(args, f"{route}_exit")
        states[route] = {"state": classify(route, (args.directory / f"{route}.txt").read_text(), code),
                         "adb_exit": code}
    if args.terrain_exit is not None:
        states["terrain"] = {**classify_terrain(
            (args.directory / "terrain.txt").read_text(), args.terrain_exit), "adb_exit": args.terrain_exit}
    print(json.dumps({"scope":"hosted-disposable-x86_64-QEMU-not-physical", "commit":args.commit,
                      "app_sha256":args.app_sha256, "test_sha256":args.test_sha256, **states}, indent=2))
    if any(item["state"] == "failed" for item in states.values()):
        return 1
    return 3 if states["export"]["state"]=="unsupported" or states.get("terrain", {}).get("state")=="unsupported" else 0


if __name__ == "__main__":
    raise SystemExit(main())
