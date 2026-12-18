#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Inspect isolated EIDOLITH Field debug artifacts (not runtime evidence)."""
import argparse
import json
from pathlib import Path
import sys
import xml.etree.ElementTree as ET
import subprocess

# The checkout is trusted and fixed by CI. Import only its adjacent shared verifier.
sys.path.insert(0, str(Path(__file__).resolve().parent))
from qualify_eidolith_ahb_apk import (BRIDGE, PREFIX, NS, RUNNER, command,
    debug_signer, digest, disabled, manifest, members, need)

FIELD=PREFIX+".preview.eidolith"
FIELD_CLASS=b"EidolithFieldNativeTerrain"
FIELD_PREFIX=b"Java_com_shamelessabyss_vesperwake_eidolith_EidolithFieldNativeTerrain_"
METHODS=tuple(x.encode() for x in ("nativeOpen","nativeSubmit","nativePoll","nativeTake","nativeClose","nativeQuarantine"))
PROOF=b"EIDOLITH_LIVE_NATIVE_FIELD_TERRAIN_PASS:"

def enabled(tool,signer,abi,app,test):
    a=manifest(tool,app,FIELD)
    t=manifest(tool,test,FIELD+".test")
    need(a.get(NS+"versionName")=="0.2.0-eidolith-field.dev" and
         a.find("application") is not None and a.find("application").get(NS+"debuggable")=="true",
         "Expected the separately versioned Field debug application")
    cases=t.findall("instrumentation")
    need(len(cases)==1 and cases[0].get(NS+"targetPackage")==FIELD and cases[0].get(NS+"name")==RUNNER,
         "Unexpected Field fixture package or runner")
    native={name:data for name,data in members(app) if name.startswith("lib/")}
    base=f"lib/{abi}/"
    need(set(native)=={base+"libvesper_wsi.so",base+"libvesper_eidolith_lab.so"},"Unexpected Field ABI or library")
    lib=native[base+"libvesper_wsi.so"]
    need(all(FIELD_PREFIX+m+b"\0" in lib for m in METHODS), "Missing exact Field JNI symbol")
    need(not any(b"EidolithAhbBridge_"+k+b"\0" in lib for k in (b"nativeBegin",b"nativeBeginTerrain")),
         "Standalone AHB JNI ABI must not be packaged in Field mode")
    need(any(PROOF in payload for name,payload in members(test) if name.endswith(".dex")),
         "Missing real-game render and fallback fixture marker")
    sig=debug_signer(signer,app)
    need(sig==debug_signer(signer,test),"Debug certificates do not match")
    return {"abi":abi,"package":FIELD,"test_package":FIELD+".test","runner":RUNNER,
            "app_sha256":digest(app),"test_sha256":digest(test),"debug_cert_sha256":sig,
            "qualified":"isolated-build-and-debug-signatures-only"}

def exclusion(tool,apk,package):
    disabled(tool,apk,package)
    for filename,payload in members(apk):
        need(FIELD_CLASS not in payload and PROOF not in payload, f"Field provider in ordinary APK: {filename}")

def main():
    cli=argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--apkanalyzer",type=Path,required=True)
    sub=cli.add_subparsers(dest="mode",required=True)
    on=sub.add_parser("enabled")
    on.add_argument("--apksigner",type=Path,required=True)
    on.add_argument("--abi",choices=("x86_64","arm64-v8a"),required=True)
    on.add_argument("app",type=Path); on.add_argument("test",type=Path)
    off=sub.add_parser("disabled")
    off.add_argument("apk",type=Path)
    off.add_argument("--package",choices=(PREFIX,PREFIX+".preview.genesis"),required=True)
    args=cli.parse_args()
    try:
        if args.mode=="disabled":
            exclusion(args.apkanalyzer,args.apk,args.package)
            print(f"EIDOLITH_FIELD_EXCLUSION_PASS: {args.package}")
        else:
            print(json.dumps(enabled(args.apkanalyzer,args.apksigner,args.abi,args.app,args.test),sort_keys=True))
    except (OSError,ValueError,ET.ParseError,subprocess.SubprocessError) as error:
        cli.exit(1,f"EIDOLITH_FIELD_PACKAGING_FAIL: {error}\n")

if __name__=="__main__":
    main()
