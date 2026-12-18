#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Match two disjoint hosted game runs. No fallback or stale log can qualify the native arm."""
import argparse
import hashlib
import json
from pathlib import Path
import re

PASS = re.compile(r"^EIDOLITH_GAME_PARITY_PASS: mode=(canvas|export) seed=(8) hole=(\d+,\d+) "
                  r"stock=(1,\d+,\d+,\d+) backendDraws=([1-9]\d*) viewport=passed resume=passed reopen=passed$", re.M)
PREFIX = "EIDOLITH_FIELD_NATIVE_ROUTE: vulkan_owned_ahb_export "
PHASES = ["candidate_ready", "first_queued", "first_fence_completed"]

def qualify(canvas, export, canvas_route, export_route):
    if canvas_route.strip():
        raise ValueError("Canvas control unexpectedly ran native code")
    if export_route.splitlines() != [PREFIX + phase for phase in PHASES]:
        raise ValueError("Native route provenance missing, duplicate or wrong")
    runs = []
    for mode, receipt in (("canvas", canvas), ("export", export)):
        matches = PASS.findall(receipt)
        if (len(matches) != 1 or receipt.count("EIDOLITH_GAME_PARITY_PASS:") != 1 or
                "EIDOLITH_GAME_PARITY_FAIL:" in receipt or matches[0][0] != mode or
                re.findall(r"^INSTRUMENTATION_CODE: (.+)$", receipt, re.M) != ["-1"]):
            raise ValueError(f"{mode} runtime did not yield one qualified receipt")
        runs.append(matches[0])
    if runs[0][1:4] != runs[1][1:4]:
        raise ValueError("Control and export gameplay outcomes diverged")
    return {"status":"PASS","scope":"hosted-disposable-x86_64-qemu",
            "seed":8, "hole_xy":list(map(int,runs[0][2].split(","))),
            "stock_moss_earth_stone_lumen":list(map(int,runs[0][3].split(","))),
            "canvas_draws":int(runs[0][4]),"export_draws":int(runs[1][4]),
            "viewport_change":True,"opaque_activity_resume":True,"durable_reopen":True,
            "physical_device":"unmeasured","game_fps":"unmeasured",
            "full_scene_window_parity":"separate-gate"}

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    for name in ("canvas","export","canvas_route","export_route","app","instrumentation"):
        parser.add_argument(name,type=Path)
    a=parser.parse_args()
    try:
        result=qualify(*(f.read_text(encoding="utf-8").replace("\r\n","\n")
                         for f in (a.canvas,a.export,a.canvas_route,a.export_route)))
        for name in ("app","instrumentation"):
            with getattr(a,name).open("rb") as apk:
                result[name+"_sha256"]=hashlib.file_digest(apk,"sha256").hexdigest()
    except (OSError,ValueError) as error:
        print(json.dumps({"status":"NONPASS","reason":str(error)}))
        return 1
    print(json.dumps(result,indent=2))
    return 0

if __name__=="__main__":
    raise SystemExit(main())
