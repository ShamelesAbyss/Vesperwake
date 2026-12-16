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

CERT = "229a11de29138dc68d5f974153c34fdc4ab8f7e6b6f71baf88cef7acd1a187e0"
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

def assemble(signed, device, note, out, sha, run):
    require(re.fullmatch("[a-f0-9]{40}", sha) and re.fullmatch(r"[1-9][0-9]*", run),
            "Expected exact source revision and workflow ID")
    require((signed / "SOURCE-COMMIT.txt").read_text().strip() == sha, "APK source differs")
    apk_hash = digest(signed / APK)
    data = json.loads((signed / "APK-QUALIFICATION.json").read_text())
    expected = dict(sha256=apk_hash, certificate_sha256=CERT, package=PKG, version_code=1,
                    version_name="0.0.1", distribution="release", file=APK,
                    bytes=(signed / APK).stat().st_size)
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
    out.mkdir()
    sources=[signed/APK,signed/"APK-QUALIFICATION.json",signed/"SOURCE-COMMIT.txt",
             device/"signed-runtime.json"]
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
    (out.parent/"READY-RELEASE-NOTES.md").write_bytes(start+notes+boundary+memorial)

if __name__ == "__main__":
    require(len(sys.argv)==7,"Expected signed-dir device-dir notes out-dir source-sha workflow-id")
    assemble(*map(Path,sys.argv[1:5]),*sys.argv[5:])
