#!/usr/bin/env python3
"""Negative production gate exercise on real nonproduction APKs. No keys, signing, or device."""
import argparse
from pathlib import Path
import subprocess
import sys

OWNER_FINGERPRINT="4a7206a2417cbe0369b512351d5523f12bd4766003e2646587770a4438b3b47f"
 
def main():
    cmd=argparse.ArgumentParser(description=__doc__)
    for p in ("verifier","build_tools","debug","preview","unsigned"):
        cmd.add_argument(p,type=Path)
    args=cmd.parse_args()

    def case(name,path,kind,expect,reason):
        proc=subprocess.run([sys.executable,str(args.verifier),str(path),"--build-tools",
            str(args.build_tools),"--kind",kind,"--owner-cert",OWNER_FINGERPRINT],
            capture_output=True,text=True,timeout=30)
        if (proc.returncode==0)!=expect:
            raise SystemExit(f"{name} returned {proc.returncode}: {proc.stderr!r}")
        content=proc.stdout if expect else proc.stderr
        if reason not in content:
            raise SystemExit(f"{name} lacked its expected confirmation: {content!r}")
        print(f"{name}: expected {'admission' if expect else 'rejection'}")

    case("standard debug as development",args.debug,"debug",True,'"distribution": "debug"')
    case("side-by-side APK as preview",args.preview,"preview",True,'"distribution": "preview"')
    case("standard debug in the release gate",args.debug,"release",False,"manifest debuggability")
    case("side-by-side APK in the release gate",args.preview,"release",False,"package")
    case("unsigned 0.0.1 rehearsal in the release gate",args.unsigned,"release",False,"apksigner")
    case("standard package presented as side-by-side",args.debug,"preview",False,"package")
    print("GENESIS_REAL_SDK_DISTRIBUTION_BOUNDARIES_PASS: two admissions, four rejections; no device")

if __name__=="__main__":
    main()
