# SPDX-License-Identifier: Apache-2.0
"""Compare actual roots_survey starts. No synthetic completion of censored routes.

Pass an output directory and ordered directories for profile 1, profile 2,
original profile 3, riser only, riser plus bearings and unseen validation.
Optionally append four "hold" then four "jump" paths for profiles 1,2,3 and
validation. All metrics are ticks of the scripted simulation, not human time.
"""
from collections import Counter
from csv import DictReader, DictWriter
from math import ceil
from pathlib import Path
import sys

def load(folder, version, count):
    with (folder / "roots-survey-starts.csv").open(encoding="utf8") as f:
        rows = list(DictReader(f))
    keyed = {(x["size"], x["seed"]): x for x in rows}
    assert len(keyed) == len(rows) == count
    assert all(x["terrain_version"] == str(version) for x in rows)
    assert all((int(x["sale_tick"]) >= 0) == (x["walk_result"] == "sold") for x in rows)
    return keyed

def emit(path, rows):
    with path.open("w", newline="", encoding="utf8") as f:
        table = DictWriter(f, fieldnames=rows[0].keys(), lineterminator="\n")
        table.writeheader()
        table.writerows(rows)

def ranks(col, values):
    values = sorted(values)
    return {f"{col}_{p}": values[ceil(len(values)*p/100)-1] if values else ""
            for p in (50, 90, 95, 100)}

def summary(title, size, rows):
    sold = [x for x in rows if x["walk_result"] == "sold"]
    tally = Counter(x["walk_result"] for x in rows)
    return dict(batch=title, size=size, attempted=len(rows), sold=len(sold),
                bearing=tally["bearing"], walk=tally["walk"], return_miss=tally["return"],
                other=len(rows)-sum(tally[k] for k in ("sold","walk","bearing","return")),
                gathered=sum(int(x["wood_tick"])>=0 for x in rows),
                **ranks("wood_tick",(int(x["wood_tick"]) for x in rows if int(x["wood_tick"])>=0)),
                **ranks("sale_tick",(int(x["sale_tick"]) for x in sold)),
                **ranks("harvest_dx",(abs(int(x["spawn_x"])-int(x["harvest_x"])) for x in sold)))

def compare(old, new, name):
    assert old.keys() == new.keys()
    both = [k for k in old if old[k]["walk_result"] == new[k]["walk_result"] == "sold"]
    delta = [int(new[k]["wood_tick"])-int(old[k]["wood_tick"]) for k in both]
    return dict(pair=name, total=len(old), both_sold=len(both),
                old_only=sum(v["walk_result"]=="sold" for v in old.values())-len(both),
                new_only=sum(v["walk_result"]=="sold" for v in new.values())-len(both),
                neither=sum(old[k]["walk_result"]!="sold" and new[k]["walk_result"]!="sold" for k in old),
                quicker=sum(x<0 for x in delta), equal=delta.count(0), slower=sum(x>0 for x in delta),
                **ranks("wood_tick_delta",delta))

def main(args):
    dst, *paths = map(Path,args)
    assert len(paths) in (6,14)
    dst.mkdir(parents=True,exist_ok=True)
    names = ["original","deep","watershed","riser","bearing","validation"]
    versions = [1,2,3,3,3,3]
    if len(paths)==14:
        for mode in ("hold","jump"):
            names.extend(mode+"_"+k for k in ("original","deep","bearing","validation"))
            versions.extend([1,2,3,3])
    runs = [load(p,v,224 if n.endswith("validation") else 3696)
            for p,v,n in zip(paths,versions,names)]
    assert not set(x[1] for x in runs[-1]) & set(x[1] for x in runs[0])
    lines,misses,pairs = [],[],[]
    for name,table in zip(names,runs):
        for size in ["all",*dict.fromkeys(k[0] for k in table)]:
            data = [x for (s,_),x in table.items() if s==size or size=="all"]
            lines.append(summary(name,size,data))
            if size=="all":
                print(name, len(data), lines[-1]["sold"], "wood p50/90/95/max",
                      *(lines[-1]["wood_tick_"+str(p)] for p in (50,90,95,100)))
        misses.extend(dict(stage=name,**v) for v in table.values() if v["walk_result"]!="sold")
    for i,j in [(0,1),(0,4),(1,4),(2,3),(3,4),(2,4)]:
        pairs.append(compare(runs[i],runs[j],names[i]+"_to_"+names[j]))
    if len(paths)==14:
        for i,j in [(0,6),(1,7),(4,8),(5,9),(6,10),(7,11),(8,12),(9,13),(10,12),(11,12)]:
            pairs.append(compare(runs[i],runs[j],names[i]+"_to_"+names[j]))
    emit(dst/"Timber-results.csv",lines)
    emit(dst/"Timber-misses.csv",misses)
    emit(dst/"Timber-paired.csv",pairs)

if __name__=="__main__":
    main(sys.argv[1:])
