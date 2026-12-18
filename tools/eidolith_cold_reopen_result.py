#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Accept only coherent staged cold-process fixture receipts; output no process ID or coordinates."""
import argparse
import json
from pathlib import Path
import re
S = re.compile(r"^EIDOLITH_COLD_PREPARED: ([1-9][0-9]{0,6}):([1-9][0-9]{0,15}):([0-9]{1,5}):([0-9]{1,5}):(1,(?:[0-9]{1,4},){2}[0-9]{1,4}):([0-9a-f]{64})$", re.M)
E = re.compile(r"^EIDOLITH_COLD_REOPEN_PASS: prior=([1-9][0-9]{0,6}) current=([1-9][0-9]{0,6}) sha=([0-9a-f]{64}) first_focused=exact fresh_native=drawn$",re.M)
ROUTE = "EIDOLITH_FIELD_NATIVE_ROUTE: vulkan_owned_ahb_export "
PHASES = ["candidate_ready","first_queued","first_fence_completed"]

def require(value):
    if not value:
        raise ValueError("cold process or fixture evidence did not qualify")

def transcript_matches(text, mark, regex):
    found=regex.findall(text)
    require(len(found)==1 and text.count(mark)==1 and "EIDOLITH_COLD_REOPEN_NONPASS" not in text and
            re.findall(r"^INSTRUMENTATION_CODE: (.+)$",text,re.M)==["-1"])
    return found[0]

def begin(text):
    pid,tick,x,y,stock,digest=transcript_matches(text,"EIDOLITH_COLD_PREPARED:",S)
    values=list(map(int,stock.split(",")))
    require(int(pid)<=4_194_304 and int(tick)<=9_007_199_254_740_991 and int(x)<=65536 and int(y)<=65536
            and str(int(x))==x and str(int(y))==y and max(values)<=1024 and
            ",".join(map(str,values))==stock)
    return pid,tick,x,y,stock,digest

def complete(a,b,route):
    pid,*_,digest=begin(a)
    prior,current,confirmed=transcript_matches(b,"EIDOLITH_COLD_REOPEN_PASS:",E)
    require(prior==pid and prior!=current and int(current)<=4_194_304 and confirmed==digest and
            route.splitlines()==[ROUTE+p for p in PHASES])
    return dict(scope="hosted-synthetic-cold-process-only",status="PASS",
                first_focused_gameplay_raster="exact",fresh_native="drawn",
                process_restarted=True,save_sha256=digest,same_process_fresh_activity_verified=False,
                device_attested=False,production_cutover=False)

def read(path):
    t=path.read_bytes()
    require(len(t)<2_000_000)
    return t.decode("utf-8",errors="strict").replace("\r\n","\n")

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("prepare",type=Path);p.add_argument("--reopen",type=Path);p.add_argument("--route",type=Path)
    p.add_argument("--part",choices=("args","pid"))
    a=p.parse_args()
    try:
        text=read(a.prepare)
        if a.part:
            require(not a.reopen and not a.route)
            row=begin(text)
            print(":".join(row) if a.part=="args" else row[0])
        else:
            require(a.reopen and a.route)
            print(json.dumps(complete(text,read(a.reopen),read(a.route))))
    except (ValueError,OSError):
        print(json.dumps({"scope":"hosted-synthetic-cold-process-only","status":"NONPASS"}))
        return 1
    return 0

if __name__=="__main__":
    raise SystemExit(main())
