"""Bounded opt-in Lumen Loom fixture format. A declared source is not an attestation."""
from dataclasses import dataclass
import hashlib
import json
import os
from pathlib import Path
import re
import stat

from terrain_atlas_manifest import MAX_BYTES, SEED, SHA, _object, _reject_number

FORMAT="vesperwake-lit-atlas"
FIXTURES=("fen_before_roof","fen_earned_roof","steppe_chime_arch","switchback_reopened")
PACKED=re.compile(r"[0-9a-f]{32}")


@dataclass(frozen=True)
class LitGrid:
    name:str
    seed:int
    x:int
    y:int
    samples:bytes


@dataclass(frozen=True)
class LitAtlas:
    source_commit:str
    sha256:str
    grids:tuple[LitGrid,...]


def parse_lit_manifest(raw, expected_source):
    if not isinstance(expected_source,str) or SHA.fullmatch(expected_source) is None:
        raise ValueError("expected an external 40-character Git source pin")
    if not 1<=len(raw)<=MAX_BYTES:
        raise ValueError("invalid lit-atlas manifest size")
    try:
        doc=json.loads(raw.decode("utf-8"),object_pairs_hook=_object,
                       parse_float=_reject_number,parse_constant=_reject_number)
    except (UnicodeError,RecursionError,json.JSONDecodeError) as exc:
        raise ValueError("invalid lit-atlas JSON") from exc
    if type(doc) is not dict or set(doc)!={"format","version","source_commit","grids"}:
        raise ValueError("unexpected lit-atlas fields")
    if doc["format"]!=FORMAT or type(doc["version"]) is not int or doc["version"]!=1:
        raise ValueError("unsupported lit-atlas format or version")
    if doc["source_commit"]!=expected_source:
        raise ValueError("lit-atlas source pin differs")
    if type(doc["grids"]) is not list or len(doc["grids"])!=len(FIXTURES):
        raise ValueError("expected four ordered lit grids")
    grids=[]
    for raw_grid,name in zip(doc["grids"],FIXTURES):
        if type(raw_grid) is not dict or set(raw_grid)!={"name","seed","x","y","samples"}:
            raise ValueError("unexpected lit grid fields")
        if raw_grid["name"]!=name:
            raise ValueError("unexpected order or name of lit grid")
        seed,x,y,samples=(raw_grid[key] for key in ("seed","x","y","samples"))
        if not isinstance(seed,str) or SEED.fullmatch(seed) is None or not -(1<<63)<=int(seed)<(1<<63):
            raise ValueError("lit grid seed must be a canonical Int64 string")
        if type(x) is not int or type(y) is not int or not -999999<=x<=999996 or not -96<=y<=124:
            raise ValueError("lit grid is outside world bounds")
        if not isinstance(samples,str) or PACKED.fullmatch(samples) is None:
            raise ValueError("expected exactly 16 lowercase-hex packed bytes")
        cells=bytes.fromhex(samples)
        for cell in cells:
            tile,sky,level=cell&7,bool(cell&8),cell>>4
            if tile>5 or (sky and tile!=0) or level>8:
                raise ValueError("invalid material, sky flag or CaveLight level")
        grids.append(LitGrid(name,int(seed),x,y,cells))
    if len({g.samples for g in grids})!=len(grids):
        raise ValueError("lit grid records must show four distinct states")
    return LitAtlas(expected_source,hashlib.sha256(raw).hexdigest(),tuple(grids))


def load_lit_manifest(path:Path, expected_source:str):
    flags=os.O_RDONLY|getattr(os,"O_NONBLOCK",0)|getattr(os,"O_NOFOLLOW",0)
    with os.fdopen(os.open(path,flags),"rb") as handle:
        info=os.fstat(handle.fileno())
        if not stat.S_ISREG(info.st_mode) or not 1<=info.st_size<=MAX_BYTES:
            raise ValueError("lit manifest must be a bounded regular file")
        return parse_lit_manifest(handle.read(MAX_BYTES+1),expected_source)
