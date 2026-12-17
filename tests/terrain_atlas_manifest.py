"""Strict version-1 terrain interchange. Claimed pin/coordinates are not authenticated here."""
from dataclasses import dataclass
import hashlib
import json
import os
import re
import stat

FORMAT="vesperwake-terrain-grid"
MAX_BYTES=4096
SHA=re.compile(r"[0-9a-f]{40}")
KEY=re.compile(r"[a-z][a-z0-9]*(?:_[a-z0-9]+)*")
SEED=re.compile(r"(?:0|-?[1-9][0-9]{0,18})")
TILES=re.compile(r"(?:0[0-5]){16}")
STAGES=("natural","earned-edit")


@dataclass(frozen=True)
class TerrainGrid:
    key:str
    seed:int
    x:int
    y:int
    stage:str
    tiles:bytes


@dataclass(frozen=True)
class TerrainAtlas:
    source_commit:str
    sha256:str
    grids:tuple[TerrainGrid,...]


def _object(pairs):
    out={}
    for k,v in pairs:
        if k in out:
            raise ValueError("duplicate field name in terrain manifest")
        out[k]=v
    return out


def _reject_number(value):
    raise ValueError("manifest number must be an integer")


def parse_manifest(raw, expected_source, *, switchback_reopen=False):
    if not isinstance(expected_source,str) or SHA.fullmatch(expected_source) is None:
        raise ValueError("expected source must be a full lowercase Git SHA")
    if not 1<=len(raw)<=MAX_BYTES:
        raise ValueError("terrain manifest size is outside the 1–4096 byte bound")
    try:
        doc=json.loads(raw.decode("utf-8"),object_pairs_hook=_object,
                       parse_float=_reject_number,parse_constant=_reject_number)
    except (UnicodeError,RecursionError,json.JSONDecodeError) as exc:
        raise ValueError("invalid terrain manifest JSON") from exc
    if type(doc) is not dict or set(doc)!={"format","version","source_commit","grids"}:
        raise ValueError("unexpected terrain manifest fields")
    if doc["format"]!=FORMAT or type(doc["version"]) is not int or doc["version"]!=1:
        raise ValueError("unsupported terrain manifest format or version")
    if doc["source_commit"]!=expected_source:
        raise ValueError("declared source commit does not match the external pin")
    if type(doc["grids"]) is not list or len(doc["grids"])!=4:
        raise ValueError("exactly four terrain grids are required")
    keys,tiles_seen,grids=set(),set(),[]
    for g in doc["grids"]:
        if type(g) is not dict or set(g)!={"key","seed","x","y","stage","tiles"}:
            raise ValueError("unexpected terrain grid fields")
        key,seed,x,y,stage,encoded=(g[name] for name in ("key","seed","x","y","stage","tiles"))
        if not isinstance(key,str) or len(key)>40 or KEY.fullmatch(key) is None or key in keys:
            raise ValueError("invalid or duplicate terrain grid key")
        if not isinstance(seed,str) or SEED.fullmatch(seed) is None or not -(1<<63)<=int(seed)<(1<<63):
            raise ValueError("seed must be a canonical signed Int64 decimal string")
        if type(x) is not int or type(y) is not int or not -999999<=x<=999996 or not -96<=y<=124:
            raise ValueError("4×4 terrain grid falls outside world bounds")
        if stage not in STAGES:
            raise ValueError("unknown terrain grid stage")
        if not isinstance(encoded,str) or TILES.fullmatch(encoded) is None or (not switchback_reopen and encoded in tiles_seen):
            raise ValueError("invalid or duplicate 16-tile grid; tile IDs must be 00–05")
        keys.add(key); tiles_seen.add(encoded)
        grids.append(TerrainGrid(key,int(seed),x,y,stage,bytes.fromhex(encoded)))
    if switchback_reopen:
        if [g.key for g in grids]!=["step_before_cut","step_materials_earned","step_built","step_reopened"] or any(
            (g.seed,g.x,g.y,g.stage)!=(-117,0,19,"earned-edit") for g in grids
        ):
            raise ValueError("not the earned Switchback source and ordered four-layer footprint")
        before,poised,built,reopened=(g.tiles for g in grids)
        treads={5,9,10}
        def changed(a,b):
            return {i for i in range(16) if a[i]!=b[i]}
        if (changed(before,poised)!={9} or before[9]!=3 or
            changed(poised,built)!=treads or
            any(poised[i]!=0 or built[i]!=3 for i in treads) or built!=reopened or
            any(built[i]!=3 for i in (13,14))):
            raise ValueError("Switchback must change the natural obstruction, exactly three placed cells, and reopen identically")
    return TerrainAtlas(expected_source,hashlib.sha256(raw).hexdigest(),tuple(grids))


def load_manifest(path, expected_source, *, switchback_reopen=False):
    # Do not block on a FIFO or read anything beyond the format bound.
    flags=os.O_RDONLY|getattr(os,"O_NONBLOCK",0)|getattr(os,"O_NOFOLLOW",0)
    with os.fdopen(os.open(path,flags),"rb") as handle:
        info=os.fstat(handle.fileno())
        if not stat.S_ISREG(info.st_mode) or not 1<=info.st_size<=MAX_BYTES:
            raise ValueError("manifest must be a bounded regular file")
        return parse_manifest(handle.read(MAX_BYTES+1),expected_source,switchback_reopen=switchback_reopen)
