#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Stage unscaled, origin-zero per-chunk inputs from the exact hosted calibration."""
import hashlib
from pathlib import Path
import struct
import sys

CASES = {
  "compact": (960,636, 6,3, "caddf4af284c54e7bb874e532fb1ce20c18214bb522a8abb4c38aef4239ed7f1",
                        "55b3026fbaf82350f01462848fe14d2cfe796d23a96c4b380c92088ec7b7561b"),
  "fold-size": (2076,2152, 36,18, "21c2286ed9680aa5ded07d2a4f4b80f417866c48ae7696f9cd1b59199568512d",
                        "eeb72d769b7550f54121f634f844bfdf5a1d7fa0b2b8c42d98d8b057d2468fe6"),
}
BANK="105b0d619e7f1a6f69613b6120a73f27a2c40f6f386523311e2ad233aba701e7"
BASE_REV="dd7d24e555a0ddf30a314c9d72ebc48fcc426800"
CHUNK=192
TILE=24

def require(test, text):
    if not test:
        raise ValueError(text)

def sha(raw):
    return hashlib.sha256(raw).hexdigest()

def read(source, name, size, expected):
    path=source/name
    require(path.stat().st_size==size, name+" size")
    raw=path.read_bytes()
    require(sha(raw)==expected, name+" SHA256")
    return raw

def chunk(ids, art):
    require(len(ids)==64 and all(-1<=id<=239 for id in ids),"canonical descriptors")
    block=bytearray(CHUNK*CHUNK*4)
    for slot,id in enumerate(ids):
        if id<0:
            continue
        xx,yy=(slot%8)*TILE,(slot//8)*TILE
        ax,ay=(id%16)*TILE,(id//16)*TILE
        for line in range(TILE):
            dst=((yy+line)*CHUNK+xx)*4
            src=((ay+line)*384+ax)*4
            block[dst:dst+TILE*4]=art[src:src+TILE*4]
    return bytes(block)

def stage(source, dest):
    require((source/"commit.txt").read_bytes()==(BASE_REV+"\n").encode("ascii"),"wrong hosted capture revision")
    art=read(source,"canonical-finished-srgb-bank.rgba",384*360*4,BANK)
    folder=dest/"edtp-intermediate"
    folder.mkdir(parents=True,exist_ok=False)
    manifest=[]
    for name,(w,h,n,occupied,packet_sha,canvas_sha) in CASES.items():
        packet=read(source,f"{name}.edtp",144+n*152,packet_sha)
        oracle=read(source,f"{name}.expected.rgba",w*h*4,canvas_sha)
        require(packet[112:144].hex()==BANK,"packet selected unrecognized bank")
        require(struct.unpack_from("<6i",packet,56)==(w,h,0,0,w,h),"packet clip")
        require(struct.unpack_from("<i",packet,108)[0]==n,"packet record count")
        manifest.append(f"{name} {w} {h} {n} {occupied} {packet_sha} {canvas_sha}")
        count=0
        for i in range(n):
            ids=struct.unpack_from("<64h",packet,144+i*152+24)
            if all(id==-1 for id in ids):
                continue
            raw=chunk(ids,art)
            require(any(raw[3::4]),"selected chunk had no visible art")
            (folder/f"{name}.{i}.rgba").write_bytes(raw)
            manifest.append(f"{name} {i} {sha(raw)}")
            count+=1
        require(count==occupied,"unexpected number of nonempty chunk inputs")
        (folder/f"{name}.edtp").write_bytes(packet)
        (folder/f"{name}.expected.rgba").write_bytes(oracle)
    (folder/"manifest.txt").write_text("\n".join(manifest)+"\n", encoding="ascii")

if __name__=="__main__":
    if len(sys.argv)!=3:
        sys.exit("usage: stage_eidolith_canonical_intermediate.py CAPSULE TEST_ASSETS")
    stage(Path(sys.argv[1]),Path(sys.argv[2]))
