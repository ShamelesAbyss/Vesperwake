# SPDX-License-Identifier: Apache-2.0
"""Extract only Vesperwake Field report counters. See docs/fold-validation.md."""
import argparse
import json
from pathlib import Path
import re
import subprocess
from xml.etree import ElementTree as ET

PKG = "com.shamelessabyss.vesperwake"
LIMIT = 2_000_000
GEOMETRY = r"(\d+) × (\d+)\s+(?:·|at)\s+(\d+) Hz(?: display)?"
SEVERITY = r"(Normal|Light|Moderate|Severe|Critical|Emergency|Shutdown|Unavailable)"
RECENT = re.compile(
    GEOMETRY + r"\s+Thermal status\s+·\s+" + SEVERITY +
    r"\s+Callbacks\s+·\s+(\d+) samples\s+Median (\d+\+?) ms\s+·\s+p95 (\d+\+?) ms"
)
TOTAL = re.compile(
    r"(Latest|Previous)\s+·\s+" + GEOMETRY +
    r"\s+(\d+) intervals\s+·\s+(\d+) over 50 ms\s+Longest (\d+) ms\s+·\s+Peak heat " +
    SEVERITY + r"\s+Unchanged Vulkan counter\s+(\d+)"
)
CROSSING = re.compile(
    r"Biome crossings\s+(\d+)\s+·\s+Gaps over 50 ms within 400 ms\s+(\d+)"
)
SURVEY = re.compile(r"Terrain surveys\s+(\d+)\s+·\s+Over budget\s+(\d+)")
HEAP = re.compile(r"Heap now\s+·\s+JVM (\d+) MiB\s+·\s+Native (\d+) MiB")


def parse(data):
    if not 0 < len(data) <= LIMIT or b"<!DOCTYPE" in data.upper():
        raise ValueError("Invalid UI dump")
    end = data.find(b"</hierarchy>")
    if end < 0:
        raise ValueError("Missing complete UI hierarchy")
    tree = ET.fromstring(data[:end + len(b"</hierarchy>")])
    visible = [n.get("text", "") for n in tree.iter("node") if n.get("package") == PKG]
    out = {}
    for text in visible:
        if match := RECENT.match(text):
            if "recent" in out:
                raise ValueError("Ambiguous interval window")
            w,h,hz,level,n,median,p95 = match.groups()
            if not 2 <= int(n) <= 240 or int(median.rstrip("+")) > int(p95.rstrip("+")):
                raise ValueError("Invalid interval window")
            out["recent"] = dict(width=int(w),height=int(h),hz=int(hz),thermal=level,
                                 samples=int(n),median_ms=median,p95_ms=p95)
            if edge := CROSSING.search(text):
                out["biome"] = dict(crossings=int(edge[1]),gaps_over_50ms_within_400ms=int(edge[2]))
            if work := SURVEY.search(text):
                out["terrain"] = dict(surveys=int(work[1]),over_budget=int(work[2]))
        if not text.startswith(("Latest ", "Previous ")):
            continue
        for row in TOTAL.finditer(text):
            name,w,h,hz,n,slow,longest,peak,repeated = row.groups()
            key = name.lower()
            if key in out or int(n) < max(2,int(slow),int(repeated)):
                raise ValueError("Inconsistent interval totals")
            out[key] = dict(width=int(w),height=int(h),hz=int(hz),intervals=int(n),
                            over_50ms=int(slow),longest_ms=int(longest),peak_thermal=peak,
                            unchanged_present=int(repeated))
        if mem := HEAP.search(text):
            out["heap_mib"] = dict(managed=int(mem[1]),native=int(mem[2]))
    if not out.keys() & {"latest","previous","recent"}:
        raise ValueError("Open Pack > Field report and scroll to Display and pacing")
    if "latest" in out and "previous" in out:
        # A refresh-rate switch alone never demonstrates a change in geometry.
        out["different_dimensions"] = any(out["latest"][key] != out["previous"][key]
                                          for key in ("width","height"))
    return out


def read_visible(serial):
    # One opt-in, paused read. No file on the device, settings edits, input,
    # package installation, raw UI logging or background polling.
    if not re.fullmatch(r"[a-zA-Z0-9._:-]{1,128}",serial) or serial.startswith("-"):
        raise ValueError("Select one ADB device serial")
    def adb(*args):
        return subprocess.run(["adb","-s",serial,*args],check=True,timeout=25,
                              stdout=subprocess.PIPE,stderr=subprocess.PIPE).stdout
    def focused():
        lines = adb("shell","dumpsys","window","windows").decode(errors="replace").splitlines()
        windows = [s.strip() for s in lines if s.strip().startswith("mCurrentFocus=")]
        return len(windows) == 1 and re.fullmatch(
            r"mCurrentFocus=Window\{[0-9a-fA-F]+ u\d+ " + re.escape(PKG) +
            r"/[\w.$]+\}",windows[0]) is not None
    if not focused():
        raise ValueError("Vesperwake must be in the foreground")
    data = adb("exec-out","uiautomator","dump","/dev/tty")
    if not focused():
        raise ValueError("Window changed during inspection")
    return parse(data)


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    source = cli.add_mutually_exclusive_group(required=True)
    source.add_argument("--xml", type=Path, help="Offline UI hierarchy")
    source.add_argument("--serial", help="One authorized device with the Field report already open")
    opts = cli.parse_args()
    try:
        if opts.xml is not None:
            with opts.xml.open("rb") as stream:
                fields = parse(stream.read(LIMIT+1))
        else:
            fields = read_visible(opts.serial)
    except (ValueError,ET.ParseError) as err:
        cli.error(str(err))
    except (OSError,subprocess.SubprocessError):
        cli.error("Unable to read the selected source")
    print(json.dumps(fields, indent=2))
