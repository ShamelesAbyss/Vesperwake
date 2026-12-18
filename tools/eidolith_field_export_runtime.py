#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Require both the original live Field gate and exact Vulkan-owned route phases."""
import argparse
import json
from pathlib import Path
import re

PHASES = ("candidate_ready", "first_queued", "first_fence_completed")
PREFIX = "EIDOLITH_FIELD_NATIVE_ROUTE: vulkan_owned_ahb_export "
LIVE = re.compile(r"EIDOLITH_LIVE_NATIVE_FIELD_TERRAIN_PASS: seed=8; visibleGpuDraws=[1-9][0-9]*; zero-GPU warm Canvas fallback hits=[1-9][0-9]*")
HEX64 = r"[a-f0-9]{64}"


def qualify(instrument, proof, route, sums):
    expected = [PREFIX + value for value in PHASES]
    lines = proof.splitlines()
    rows = sums.splitlines()
    paths = ("Vesperwake-Eidol-Field-x86_64-debug.apk", "Vesperwake-Eidol-Field-x86_64-test.apk")
    match = [re.fullmatch(f"({HEX64})  {re.escape(name)}", line) for name, line in zip(paths, rows)]
    verified = len(rows) == 2 and len(match) == 2 and all(match)
    if verified:
        app_sum, test_sum = (row[1] for row in match)
    else:
        app_sum, test_sum = None, None
    gated = bool(not instrument and verified and len(lines) == 5 and
                 lines[:4] == ["scope=disposable-QEMU", "status=PASS",
                              f"app_sha256={app_sum}", f"test_sha256={test_sum}"] and
                 LIVE.fullmatch(lines[4]))
    routed = route.splitlines() == expected
    return {"status":"PASS" if gated and routed else "NONPASS", "existing_live_gate":gated,
            "exact_export_route":routed, "instrumentation_wrapper_exit":instrument,
            "app_sha256":app_sum, "test_sha256":test_sum,
            "observed_route_phases":[line[len(PREFIX):] for line in route.splitlines() if line.startswith(PREFIX)],
            "window_pixel_parity":"unmeasured", "physical_device":"unmeasured"}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("status", type=int)
    p.add_argument("commit")
    p.add_argument("proof", type=Path)
    p.add_argument("route", type=Path)
    p.add_argument("sums", type=Path)
    a = p.parse_args()
    if not re.fullmatch(r"[a-f0-9]{40}",a.commit):
        p.error("Invalid source identity")
    values = [(f.read_text() if f.is_file() else "") for f in (a.proof,a.route,a.sums)]
    result=qualify(a.status,*values)
    print(json.dumps({"scope":"hosted-disposable-x86_64-QEMU-not-physical",
                      "commit":a.commit, **result},indent=2))
    return 0 if result["status"] == "PASS" else 1


if __name__ == "__main__":
    raise SystemExit(main())
