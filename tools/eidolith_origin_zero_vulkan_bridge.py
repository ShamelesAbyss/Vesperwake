# SPDX-License-Identifier: Apache-2.0
"""Diagnostic-only bridge: 1:1 native atlas sampling -> immutable test input."""
from pathlib import Path
import argparse, shutil, struct
from stage_eidolith_canonical_intermediate import CASES, BANK, read, require, sha, stage

SIDE=192
STRIDE_BYTES=SIDE*4
CHUNK_BYTES=SIDE*STRIDE_BYTES
COLUMNS=3
NAMES=list(CASES)

def index(name, directory):
    packet=(directory/f"{name}.edtp").read_bytes()
    w,h,n,occupied,packet_hash,_=CASES[name]
    require(sha(packet)==packet_hash and len(packet)==144+n*152,"wrong canonical EDTP packet")
    indices=[]
    ids=[]
    for i in range(n):
        data=packet[144+152*i:144+152*(i+1)]
        words=struct.unpack_from("<64h",data,24)
        if not all(word==-1 for word in words):
            indices.append(i)
            ids.append(data[24:])
    require(len(indices)==occupied and occupied%COLUMNS==0,"nonempty/batch count")
    return packet,indices,ids

def geometries(seq):
    for i, item in enumerate(seq):
        x,y=i%COLUMNS,i//COLUMNS
        yield (x,y,x*SIDE,y*SIDE,(x+1)*SIDE,(y+1)*SIDE,item)

def prepare(scoped, originals_root, workspace):
    stage(scoped, originals_root)
    originals=originals_root/"edtp-intermediate"
    out=workspace/"gpu-input"; out.mkdir()
    (out/"canonical-finished-srgb-bank.rgba").write_bytes(read(scoped,"canonical-finished-srgb-bank.rgba",552960,BANK))
    for name in NAMES:
        original,indices,ids=index(name,originals)
        rows=len(indices)//COLUMNS
        w,h=COLUMNS*SIDE,rows*SIDE
        grid=bytearray(original[:144])
        # Immutable original descriptors and art identity; new diagnostic grid,
        # six axes/stamp fields retained as provenance, distinct packet hashes.
        struct.pack_into("<10i3fi",grid,56,w,h,0,0,w,h,0,0,COLUMNS*8,rows*8,0.,0.,24.,len(indices))
        for x,y,l,t,r,b,words in geometries(ids):
            grid.extend(struct.pack("<6i",x,y,l,t,r,b)+words)
        (out/f"{name}.edtp").write_bytes(grid)
        # Independently compose the expected byte raster covered by the GPU SSBO.
        expected=bytearray(w*h*4)
        for _,_,l,t,_,_,key in geometries(indices):
            chunk=(originals/f"{name}.{key}.rgba").read_bytes()
            for j in range(SIDE):
                dest=((t+j)*w+l)*4
                expected[dest:dest+STRIDE_BYTES]=chunk[j*STRIDE_BYTES:(j+1)*STRIDE_BYTES]
        (out/f"{name}.rgba").write_bytes(expected)

def publish_owned(originals_root, snapshots, out):
    source=originals_root/"edtp-intermediate"
    require(not out.exists(),"fixture output must not preexist")
    staging=out.with_name(out.name+".incomplete")
    require(not staging.exists(),"stale fixture output")
    (staging/"edtp-intermediate").mkdir(parents=True)
    result=staging/"edtp-intermediate"
    provenance=[]
    for name in NAMES:
        _,indices,_=index(name,source)
        relative=f"{name}.rgba"
        raw=(snapshots/relative).read_bytes()
        require(len(raw)==len(indices)*CHUNK_BYTES,"readback bounds mismatch")
        provenance.append(f"{name} batch_sha256={sha(raw)} chunks={len(indices)} bytes={len(raw)}")
        width=COLUMNS*SIDE
        for _,_,l,t,_,_,key in geometries(indices):
            data=b"".join(raw[((t+j)*width+l)*4:((t+j)*width+l)*4+STRIDE_BYTES] for j in range(SIDE))
            independent=(source/f"{name}.{key}.rgba").read_bytes()
            require(data==independent,f"{name}.{key} exact native ownership/data check")
            (result/f"{name}.{key}.rgba").write_bytes(data)
        for suffix in ("edtp","expected.rgba"):
            shutil.copyfile(source/f"{name}.{suffix}",result/f"{name}.{suffix}")
    shutil.copyfile(source/"manifest.txt",result/"manifest.txt")
    staging.rename(out)
    print("\n".join(provenance))

p=argparse.ArgumentParser(description=__doc__)
sub=p.add_subparsers(dest="step",required=True)
for step,items in (("prepare",["capsule","cpu-assets","workspace"]),("publish-owned",["cpu-assets","snapshots","android-assets"])):
    cmd=sub.add_parser(step)
    for item in items: cmd.add_argument(item,type=Path)
ns=p.parse_args()
paths=[value for key,value in vars(ns).items() if key!="step"]
(prepare if ns.step=="prepare" else publish_owned)(*paths)
