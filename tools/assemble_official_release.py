#!/usr/bin/env python3
"""Assemble release assets only from matching signed and black-box Android evidence."""
import hashlib
import json
from pathlib import Path
import re
import shutil
import sys
import zlib

from official_capture_metadata import CAPTURE_ROLES, describe_capture, matches_capture
from verify_android_capture_png import MAX_FILE

CERT = "4a7206a2417cbe0369b512351d5523f12bd4766003e2646587770a4438b3b47f"
APK = "Vesperwake-v0.0.1-android.apk"
PKG = "com.shamelessabyss.vesperwake"
REPO = "ShamelesAbyss/Vesperwake"

def require(ok, message):
    if not ok:
        raise SystemExit(message)

def digest(path):
    require(path.is_file() and not path.is_symlink(), f"Invalid evidence file: {path.name}")
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()

def assemble(signed, device, note, out, sha, run, version="0.0.1"):
    versions = {"0.0.1":1,"0.0.2":2}
    require(version in versions,"Unrecognized official release version")
    apk = f"Vesperwake-v{version}-android.apk"
    require(re.fullmatch("[a-f0-9]{40}", sha) and re.fullmatch(r"[1-9][0-9]*", run),
            "Expected exact source revision and workflow ID")
    require((signed / "SOURCE-COMMIT.txt").read_text().strip() == sha, "APK source differs")
    apk_hash = digest(signed / apk)
    data = json.loads((signed / "APK-QUALIFICATION.json").read_text())
    expected = dict(sha256=apk_hash, certificate_sha256=CERT, package=PKG, version_code=versions[version],
                    version_name=version, distribution="release", file=apk,
                    bytes=(signed / apk).stat().st_size)
    require(all(data.get(k)==v for k,v in expected.items()) and data.get("debuggable") is False,
            "APK metadata does not match owner release requirements")
    runtime = json.loads((device / "signed-runtime.json").read_text())
    require(runtime.get("sha256")==apk_hash and runtime.get("package")==PKG and runtime.get("seed")==8 and
            runtime.get("source_commit")==sha and runtime.get("workflow_run")==run and
            runtime.get("instrumented") is False and runtime.get("physical_device") is False,
            "Missing matching black-box signed Android result")
    before,moved,restored=(runtime.get(k) for k in ("before","moved","restored"))
    require(all(isinstance(pair,list) and len(pair)==2 and all(type(i) is int for i in pair)
                for pair in (before,moved,restored)) and moved==restored and moved[0]>before[0],
            "Missing actual movement and restored position")
    require("SIGNED_ANDROID_STAGE: SIGNED_ANDROID_SMOKE_PASS" in (device/"official-smoke.log").read_text().splitlines(),
            "Missing completion sentinel")
    expected_captures=runtime.get("captures")
    require(isinstance(expected_captures,dict) and expected_captures.keys()==CAPTURE_ROLES.keys(),
            "Missing exact signed capture roles")
    verified_captures={}
    for role,name in CAPTURE_ROLES.items():
        path=device/name
        require(path.is_file() and not path.is_symlink(), f"Invalid signed capture {name}")
        try:
            with path.open("rb") as capture:
                raw_capture=capture.read(MAX_FILE+1)
            measured=describe_capture(raw_capture)
        except (OSError, ValueError, zlib.error) as error:
            raise SystemExit(f"Invalid signed capture {name}: {error}") from error
        require(matches_capture(expected_captures[role],measured), f"Signed capture differs from runtime role {role}")
        verified_captures[name]=(raw_capture,measured["sha256"])
    require(len({sha for _,sha in verified_captures.values()})==len(CAPTURE_ROLES),
            "Signed capture roles must be distinct")
    opening = []
    if version == "0.0.2":
        from verify_cinematic_apk import verify
        verify(signed / apk)
        trace = device / "awakening-runtime.json"
        opening_png = device / "signed-opening.png"
        report = json.loads(trace.read_text())
        require(report.get("sha256")==apk_hash and report.get("source_commit")==sha and
                report.get("workflow_run")==run and report.get("physical_device") is False,
                "Opening evidence is from a different candidate")
        require(all(report.get(k) is True for k in (
            "complete","replay","skipped","setting_persisted","backgrounded","rotation","in_place_upgrade","restored_world"))
            and report.get("previous_apk_sha256") ==
            "d4c5f9276337083c50d06c6ef0a072a6f2695038ee4944a42d8409b919ef980b",
            "Missing successful cinematic and signed v0.0.1 in-place upgrade evidence")
        require(type(report.get("prewarm_bytes")) is int and 0 < report["prewarm_bytes"] <= 1_000_000,
                "Missing measured prepared atlas handoff")
        dimensions = [report.get(k) for k in ("compact_video_px","expanded_video_px","landscape_video_px")]
        require(all(isinstance(d,list) and len(d)==2 and all(type(v) is int and v>0 for v in d)
                    and d[0]*9==d[1]*16 for d in dimensions) and dimensions[0]!=dimensions[1] and dimensions[0]!=dimensions[2],
                "Missing actual compact and expanded 16:9 video evidence")
        before_stock, after_stock = (report.get(k) for k in ("inventory_before","inventory_after"))
        require(isinstance(before_stock,dict) and before_stock.keys()=={"Earth","Moss","Stone","Lumen"}
                and all(type(v) is int and v>=0 for v in before_stock.values()) and before_stock==after_stock,
                "Missing matching inventory after upgrade")
        with opening_png.open("rb") as image:
            measured = describe_capture(image.read(MAX_FILE+1))
        require(matches_capture(report.get("capture"), measured) and
                measured["width"]>measured["height"] and measured["sha256"] not in {h for _,h in verified_captures.values()},
                "Opening capture is missing or not distinct")
        opening = [trace,opening_png]
    out.mkdir()
    sources=[signed/apk,signed/"APK-QUALIFICATION.json",signed/"SOURCE-COMMIT.txt",
             device/"signed-runtime.json",*opening]
    for source in sources:
        digest(source)
        shutil.copyfile(source,out/source.name)
    for name,(raw_capture,_) in verified_captures.items():
        (out/name).write_bytes(raw_capture)
    (out/"SHA256SUMS.txt").write_text("".join(
        f"{digest(out/name)}  {name}\n" for name in [*(x.name for x in sources),*verified_captures]))
    raw=note.read_bytes()
    boundary=b"## In memory\n"
    require(raw.count(boundary)==1,"No exact memorial boundary")
    start,memorial=raw.split(boundary)
    notes=(
        "## Download and verification\n\n"
        "Install the signed APK attached below. The Android manifest requires 8.0 (API 26) or newer; "
        "the signed gameplay and save test ran on Android 15 (API 35) in an emulator.\n\n"
        f"- APK SHA-256: {apk_hash}\n- Signing certificate SHA-256: {CERT}\n"
        f"- [Tested source](https://github.com/{REPO}/commit/{sha}) · "
        f"[Signed Android workflow](https://github.com/{REPO}/actions/runs/{run})\n"
        f"- The signed APK created seed 8, moved from {tuple(before)} to {tuple(moved)}, "
        f"and reopened at {tuple(restored)}. Both screenshots are attached.\n\n"
        "Android cannot replace a same-package APK signed by a different key. "
        "The separately identified Genesis preview can coexist with the official APK.\n\n"
    ).encode()
    if version == "0.0.2":
        notes += ("The signed candidate also completed the opening cinematic, replayed and skipped it, retained the "
                  "autoplay preference, preserved playback through landscape rotation, and upgraded the official v0.0.1 installation without clearing the world. "
                  "Opening and gameplay captures and machine-readable evidence are attached.\n\n").encode()
    (out.parent/"READY-RELEASE-NOTES.md").write_bytes(start+notes+boundary+memorial)

if __name__ == "__main__":
    require(len(sys.argv) in (7,8),"Expected signed-dir device-dir notes out-dir source-sha workflow-id")
    assemble(*map(Path,sys.argv[1:5]),*sys.argv[5:])
