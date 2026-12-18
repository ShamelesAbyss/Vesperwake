# SPDX-License-Identifier: Apache-2.0
"""Extract only the already inventoried trusted host bundle; never launches guest."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import tarfile
import xml.etree.ElementTree as ET

SHA="d8e5dfa563ff838e4ab42240f79dd20d3bb3a6740be9b3e8dded56f91aca4d51"
SIZE=934332700
LAUNCH="0086f2196dfee6d0f4888a006a2c71dcabd3137c1798eaf4981b58871d87ee29"
REQUIRED=set(("system_image_dir vm_manager crosvm_binary num_instances daemon device_external_network "
              "enable_tap_devices start_webrtc run_adb_connector adb_mode vhost_user_vsock enable_virtiofs "
              "enable_usb enable_wifi report_anonymous_usage_stats use_overlay gpu_mode enable_sandbox").split())
def need(ok,msg):
    if not ok:raise ValueError(msg)
def sha(p):
    with p.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()
def flags(raw):
    need(0<len(raw)<=4*1024**2 and b"<!DOCTYPE" not in raw.upper() and b"<!ENTITY" not in raw.upper(),"unsafe or absent help XML")
    start=raw.find(b"<AllFlags>");end=raw.rfind(b"</AllFlags>")
    need(start>=0 and end>start,"missing gflags XML root")
    root=ET.fromstring(raw[start:end+11]);known={}
    for flag in root.findall("flag"):
        name=flag.findtext("name");typ=flag.findtext("type")
        if name in REQUIRED:
            need(name not in known and re.fullmatch(r"[A-Za-z0-9_]+",typ or ""),"duplicate/invalid gflag")
            known[name]=typ
    return dict(known=known,missing=sorted(REQUIRED-known.keys()))
def unpack(args):
    p,h=args.archive,args.host
    need(p.stat().st_size==SIZE and sha(p)==SHA,"host archive digest")
    h.mkdir(mode=0o700)
    with tarfile.open(p,"r:gz") as z:
        z.extractall(h,filter="data")  # exact known bytes; data filter also prevents outside-tree paths
    binpath=(h/"bin/launch_cvd").resolve(strict=True)
    need(binpath==h/"bin/cvd_internal_start" and sha(binpath)==LAUNCH,"different launcher")
    rel=[]
    for candidate in h.rglob("*"):
        n=candidate.relative_to(h).as_posix()
        if any(word in n.casefold() for word in ("crosvm","minijail","seccomp","sandbox")):
            rel.append(n)
    w=h/"bin/crosvm"
    raw=w.read_bytes()
    need(len(raw)<65536 and raw.startswith(b"#!"),"unexpected crosvm wrapper")
    paths=sorted(set(x.decode("ascii") for x in re.findall(rb"[a-zA-Z_][a-zA-Z0-9_./-]{2,120}",raw)
                          if any(k in x.lower() for k in (b"cros",b"jail",b"empt",b"runfile",b"binary",b"bin/"))))
    print("EIDOLITH_AOSP_HOST_EXTRACTED "+json.dumps({"related":sorted(rel)[:120],"wrapper_tokens":paths[:50],
          "launch_sha_verified":True,"guest_images_present":False,"guest_booted":False},sort_keys=True))

def main():
    p=argparse.ArgumentParser(); sub=p.add_subparsers(dest="action",required=True)
    e=sub.add_parser("unpack"); e.add_argument("archive",type=Path);e.add_argument("host",type=Path)
    h=sub.add_parser("parse"); h.add_argument("stdout",type=Path);h.add_argument("stderr",type=Path);h.add_argument("status",type=int)
    a=p.parse_args()
    if a.action=="unpack":unpack(a);return
    need(a.status in (0,1),"help command returned unexpected status")
    pieces=[x.read_bytes() for x in (a.stdout,a.stderr) if x.stat().st_size<=4*1024**2]
    combined=next((x for x in pieces if b"<AllFlags>" in x),b"")
    info=flags(combined)
    print("EIDOLITH_AOSP_HELP_SCHEMA "+json.dumps(info,sort_keys=True))
    need(not info["missing"],"required launch flags not present")
if __name__=="__main__":
    try:main()
    except (OSError,ValueError,tarfile.TarError,ET.ParseError) as e:sys.exit("EIDOLITH_AOSP_NO_BOOT_HELP_NONPASS "+str(e))
