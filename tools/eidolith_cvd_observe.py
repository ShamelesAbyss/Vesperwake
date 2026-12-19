# SPDX-License-Identifier: Apache-2.0
"""Passive, finite same-UID proc topology sampler. No argv, env, or fd reads."""
import json
import os
from pathlib import Path
import sys
import time

MAX_EVENTS = 64
HOST = "/eid/host/bin/"
COMPONENTS = {"cvd", "cvd_internal_start", "launch_cvd", "cvd_refresh_groups",
              "assemble_cvd", "run_cvd", "process_sandboxer", "sandboxer_proxy",
              "crosvm", "crosvm_bin", "crosvm.real", "bash", "dash", "sleep"}

def kind(path):
    if path in {HOST + "x86_64-linux-gnu/crosvm", HOST + "prebuilts/crosvm"}:
        return "host/crosvm"
    name = path.rsplit("/", 1)[-1]
    if name not in COMPONENTS:
        return "other"
    if path == HOST + name:
        return "host/" + name
    if path == "/usr/bin/" + name:
        return "system/" + name
    if path == "/usr/lib/cuttlefish-common/bin/" + name:
        return "distro/" + name
    return "other"

def pid_stat(path):
    # comm can contain spaces or ')'; the final ')' ends the comm field.
    fields = (path / "stat").read_bytes().rsplit(b")", 1)[1].split()
    return int(fields[1]), int(fields[19])  # PPID and starttime

def snapshot(proc="/proc"):
    rows = {}
    uid = os.getuid()
    for d in Path(proc).iterdir():
        if not d.name.isdecimal():
            continue
        try:
            if d.stat().st_uid != uid:
                continue
            ppid, start = pid_stat(d)
            try:
                label = kind(os.readlink(d / "exe"))
            except OSError:
                label = "unobserved"
            if (ppid, start) == pid_stat(d) and d.stat().st_uid == uid:
                rows[int(d.name)] = (ppid, start, label)
        except (OSError, ValueError, IndexError):
            continue
    return rows

def subtree(rows, root, previously_seen):
    found = {pid for pid, row in rows.items()
             if (pid, row[1]) in previously_seen}
    if root in rows:
        found.add(root)
    while True:
        new = {pid for pid, row in rows.items() if row[0] in found} - found
        if not new:
            return found
        found |= new

def sample(root, seconds=12):
    end = time.monotonic() + seconds
    old = set()
    emitted = set()
    root_start = None
    while time.monotonic() < end and len(emitted) < MAX_EVENTS:
        rows = snapshot()
        if root in rows and root_start is None:
            root_start = rows[root][1]
        anchor = root if root in rows and rows[root][1] == root_start else -1
        nodes = subtree(rows, anchor, old)
        old |= {(pid, rows[pid][1]) for pid in nodes}
        for pid in sorted(nodes):
            ppid, start, label = rows[pid]
            if label in ("unobserved", "other") and pid != anchor:
                continue
            parent = rows.get(ppid, (0, 0, "unobserved"))[2]
            key = (pid, start, ppid, label, parent)
            if key in emitted:
                continue
            print("EIDOLITH_CVD_PROCESS " + json.dumps({
                "pid": pid, "ppid": ppid, "exe": label, "parent_exe": parent,
            }, sort_keys=True), flush=True)
            emitted.add(key)
            if len(emitted) == MAX_EVENTS:
                break
        if root_start is not None and not nodes:
            break
        time.sleep(0.015)
    print("EIDOLITH_CVD_PROCESS_SAMPLE_DONE events=" + str(len(emitted)),
          flush=True)

if __name__ == "__main__":
    if len(sys.argv) != 2 or not sys.argv[1].isascii() or not sys.argv[1].isdigit():
        raise SystemExit("invalid boot supervisor pid")
    sample(int(sys.argv[1]))
