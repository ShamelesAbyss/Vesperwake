"""Produce exact four Sandbox atlas grids and independent expected RGBA8 bytes."""
import argparse
import hashlib
from pathlib import Path
import sys

p=argparse.ArgumentParser(description=__doc__)
p.add_argument('repo',type=Path)
p.add_argument('out',type=Path)
a=p.parse_args()
sys.path.insert(0,str(a.repo/'tests'))
from terrain_atlas_manifest import load_manifest
from terrain_atlas_reference import atlas_bytes

pin='dc40692edd4c5483d469aaa1a3fca403b45e13df'
m=load_manifest(a.repo/'docs/evidence/genesis/sandbox-world-atlas.json',pin)
if m.sha256!='f13244df419797da45987a40efaee4cf2f710ae528e60314cccd90280a9202ff':
    raise SystemExit('unexpected terrain manifest bytes')
rgba=b"".join(atlas_bytes([g.tiles[i:i+4] for i in range(0,16,4)]) for g in m.grids)
if len(rgba)!=16384 or hashlib.sha256(rgba).hexdigest()!='5b68fe275dc89ee76ffabb476e99972eb3f90f019ceb8f649e7aa9964c471c25':
    raise SystemExit('unexpected independent terrain oracle bytes')
with (a.out/'grids.txt').open('x') as out:
    out.write(' '.join(g.tiles.hex() for g in m.grids)+'\n')
with (a.out/'oracle.rgba').open('xb') as out:
    out.write(rgba)
