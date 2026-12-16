"""Read pinned recursive Git trees, compute a virtual no-ref integration plan."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import tempfile

HEX=re.compile(r"[0-9a-f]{40}")
PATH=re.compile(r"[-A-Za-z0-9_. /]+")
KNOWN="tools/verify_android_capture_png.py"
PIN_GAME="18c39971c849735c32b054422f71df197820d043"
PIN_OFFICIAL="28d8c78f2c74b2cfc29dd8ccfe36a1de89506f47"

def digest(parts,git_dir=None):
    nested={}
    for path,(mode,oid) in parts.items():
        c=nested
        chunks=path.split("/")
        assert all(chunk not in ("","..",".",".git") for chunk in chunks)
        for p in chunks[:-1]:
            c=c.setdefault(p,{})
            assert isinstance(c,dict)
        assert chunks[-1] not in c
        c[chunks[-1]]=(mode,oid)
    def simple(tree):
        entries=[]
        for name,row in tree.items():
            if isinstance(row,dict):
                entries.append((name,"40000",simple(row)))
            else:
                entries.append((name,row[0],row[1]))
        entries.sort(key=lambda item:(item[0]+("/" if item[1]=="40000" else "")).encode())
        raw=b"".join(mode.encode()+b" "+name.encode()+b"\0"+bytes.fromhex(oid) for name,mode,oid in entries)
        calculated=hashlib.sha1(b"tree "+str(len(raw)).encode()+b"\0"+raw).hexdigest()
        if git_dir is not None:
            records=b"".join(f"{mode} {'tree' if mode=='40000' else 'blob'} {oid}\t{name}".encode()+b"\0"
                            for name,mode,oid in entries)
            actual=subprocess.run(["git","--git-dir",str(git_dir),"mktree","--missing","-z"],input=records,
                                  stdout=subprocess.PIPE,stderr=subprocess.PIPE,check=True).stdout.decode().strip()
            assert calculated==actual,(calculated,actual)
        return calculated
    return simple(nested)

def read(directory,name):
    j=json.loads((directory/(name+".json")).read_text())
    assert j["truncated"] is False and HEX.fullmatch(j["sha"])
    leaves={}
    for r in j["tree"]:
        if r["type"]=="tree":
            continue
        path,mode,oid=r["path"],r["mode"],r["sha"]
        assert r["type"]=="blob" and mode in ("100644","100755") and PATH.fullmatch(path) and HEX.fullmatch(oid)
        assert path not in leaves
        leaves[path]=mode,oid
    assert digest(leaves)==j["sha"],name
    return j["sha"],leaves

def combine(base,game,official):
    combined={}
    conflicts=[]
    for path in sorted(base.keys()|game.keys()|official.keys()):
        b,g,s=base.get(path),game.get(path),official.get(path)
        if g==s or s==b: chosen=g
        elif g==b: chosen=s
        elif path==KNOWN and b is None and g==("100644",PIN_GAME) and s==("100644",PIN_OFFICIAL):
            conflicts.append(path)
            chosen=s
        else:
            raise ValueError("Unsettled overlap: "+path)
        if chosen: combined[path]=chosen
    if conflicts != [KNOWN]:
        raise ValueError(f"Expected one specifically reviewed add/add overlap; got {conflicts}")
    for protected in ("README.md","LICENSE"):
        if not base.get(protected) or not base[protected]==game.get(protected)==official.get(protected)==combined.get(protected):
            raise ValueError("Protected file mismatch: "+protected)
    return combined,conflicts

if __name__=="__main__":
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument("directory",type=Path,help="Directory with the three recursive trees as main.json, game.json and official.json")
    args=ap.parse_args()
    if not __debug__:
        raise SystemExit("Run this proof without Python optimization so all identity checks execute")
    source=[read(args.directory,k) for k in ("main","game","official")]
    combined,conflicts=combine(*(paths for _,paths in source))
    with tempfile.TemporaryDirectory(prefix="genesis-no-ref-tree-") as scratch:
        repo=Path(scratch)/"objects-only"
        subprocess.run(["git","init","-q","--bare",str(repo)],check=True)
        for known,leaves in source: assert digest(leaves,repo)==known
        result=digest(combined,repo)
    print(json.dumps({"main_tree":source[0][0],"game_tree":source[1][0],"release_tree":source[2][0],
                      "prospective_tree":result,"paths":len(combined),"explicit_overlap":conflicts,
                      "repository_writes":False,"approval_for_release_inferred":False},indent=2))
