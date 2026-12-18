#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Analyze explicit local, test-only Field export laps, which never represent FPS."""
import argparse
import json
import re
import sys

POINTS = ("before_submit_ns", "submit_return_ns", "fence_seen_ns", "take_return_ns")
STATES = {"ready", "cancelled", "timeout", "device_lost", "driver_error", "unsupported", "busy"}
PHASES = ("cold", "warm")
CPU = ("destination", "terrain_queue", "atlas", "commands", "recording", "queue_submit")


def percentile(values, n):
    values = sorted(values)
    return values[(len(values)*n+99)//100-1] if values else None


def analyze(record):
    required = {"route", "clock", "base_commit", "apk_sha256", "scope", "samples"}
    if set(record) != required or record["route"] != "vulkan_owned_ahb_export" or record["clock"] != "boottime":
        raise ValueError("wrong trace schema, route, or clock")
    if record["scope"] != "hosted_disposable_qemu" or not re.fullmatch("[0-9a-f]{40}",record["base_commit"]):
        raise ValueError("invalid trace/source scope")
    if not re.fullmatch("[0-9a-f]{64}", record["apk_sha256"]):
        raise ValueError("invalid APK identity")
    rows = record["samples"]
    if not isinstance(rows,list) or not 1 <= len(rows) <= 128:
        raise ValueError("invalid sample limit")
    counts = dict.fromkeys(sorted(STATES), 0)
    metrics = {phase: {k: [] for k in ("native_submit_wall", "submit_to_observed_fence", "fence_to_native_take")} for phase in PHASES}
    latest = 0
    cpu = {phase: {k: [] for k in (*CPU, "unattributed")} for phase in PHASES}
    for index,row in enumerate(rows):
        if row.get("seq") != index or type(row.get("seq")) is not int:
            raise ValueError("missing or duplicate sample sequence")
        phase = "cold" if index == 0 else "warm"
        if row.get("phase") != phase or row.get("state") not in STATES:
            raise ValueError("invalid phase or outcome")
        counts[row["state"]] += 1
        if row["state"] != "ready":
            if set(row) != {"seq","phase","state"}:
                raise ValueError("rejected samples must not carry latency claims")
            if index != len(rows)-1:
                raise ValueError("no continuation after nonready sample")
            continue
        if set(row) not in ({"seq","phase","state",*POINTS}, {"seq","phase","state",*POINTS,"submit_cpu_ns"}):
            raise ValueError("missing or unexpected evidence fields")
        values = [row[key] for key in POINTS]
        if any(type(v) is not int or not 1 <= v <= 2**63-1 for v in values) or values[0]<latest:
            raise ValueError("invalid clock or overlapping job")
        if any(x>y for x,y in zip(values,values[1:])):
            raise ValueError("nonmonotonic job")
        latest=values[-1]
        if "submit_cpu_ns" in row:
            stages = row["submit_cpu_ns"]
            if not isinstance(stages, dict) or set(stages) != set(CPU) or any(type(v) is not int or v < 0 for v in stages.values()):
                raise ValueError("invalid native CPU stages")
            remainder = values[1] - values[0] - sum(stages.values())
            if remainder < 0:
                raise ValueError("native CPU stages overlap or exceed submit wall")
            for name, value in stages.items():
                cpu[phase][name].append(value)
            cpu[phase]["unattributed"].append(remainder)
        for data,x,y in zip(metrics[phase].values(),values,values[1:]):
            data.append(y-x)
    distributions = {}
    for phase,stage in metrics.items():
        distributions[phase]={k:{"samples":len(v),"p50_ns":percentile(v,50),"p95_ns":percentile(v,95),
                                 "p99_ns":percentile(v,99)} for k,v in stage.items()}
    split = {phase: {k: {"samples":len(v),"p50_ns":percentile(v,50),"p95_ns":percentile(v,95),"p99_ns":percentile(v,99)}
                    for k,v in stages.items()} for phase,stages in cpu.items() if stages["unattributed"]}
    if split and any(len(cpu[phase]["unattributed"]) != len(metrics[phase]["native_submit_wall"]) for phase in PHASES):
        raise ValueError("incomplete native CPU evidence")
    return {**({"submit_host_cpu_wall_ns":split} if split else {}), "route":record["route"],"scope":record["scope"],"counts":counts,
            "distributions":distributions,"gpu_duration":"unmeasured","window_fps":"unmeasured",
            "whole_run_qualified": bool(counts["ready"]==len(rows) and len(rows)>=33)}


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("trace",type=argparse.FileType("r"))
    try:
        out=analyze(json.load(p.parse_args().trace))
        print(json.dumps(out,indent=2))
        return 0 if out["whole_run_qualified"] else 1
    except (TypeError,ValueError):
        print("Malformed or unqualified Field export trace.",file=sys.stderr)
        return 2


if __name__=="__main__":
    raise SystemExit(main())
