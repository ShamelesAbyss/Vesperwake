# SPDX-License-Identifier: Apache-2.0
"""Review downloaded River artifacts, decode their captures and reconcile saves.

Usage: python tools/river_evidence_review.py <head> <tree> <output.csv> <lane=folder> ...
Use --witchlight before <head> to require the illustrated opening, storage and paid preparations.
The input should be freshly downloaded per-lane run directories. No raw saves.
"""
import csv
import hashlib
import io
import json
import re
import sys
from pathlib import Path
from river_captures import check_image, check_kestrel, check_roost

EXPECTED = {"bells": 1, "aurora": 2, "salvage": 2, "supper": 1, "rot": 2, "bloom": 2, "classic": 2, "lodge": 3, "pool": 3, "overdrive": 3, "reeds": 3, "watershed": 3, "horizon": 3, "upgrade": 3,
            "outpost": 7, "35": 16, "37": 3, "slim": 0, "flight": 3}

def require(ok, detail):
    if not ok:
        raise ValueError(detail)

def roof_marks(frame, name, x, y):
    require(frame.size == (1040, 850), ("Moonfir display", name))
    photo = frame.convert("RGB")
    pixels = photo.load()
    # The lodge leg uses 160 dpi and the default wide zoom of 1.35.
    # Discover the actual letterbox, then project the three-tile roof.
    first = next((i for i in range(250) if pixels[10, i] != pixels[10, 0]), None)
    last = next((i for i in range(849, 599, -1) if pixels[10, i] != pixels[10, 849]), None)
    require(first is not None and last is not None, ("Missing Moonfir field", name))
    ox = round(520 + (294.5 - x) * 27)
    oy = round((first + last + 1) / 2 + (4 - y) * 27)
    def patch(left, bottom, right, top, test):
        return sum(test(*pixels[ox + dx, oy - dz]) for dx in range(left, right) for dz in range(bottom, top))
    # Separated marks. A sunset, chimney or amber UI label is insufficient.
    tail = patch(-27, 10, -9, 22, lambda r, g, b: r >= 110 and r > g + 45 and r > b + 45)
    cap = patch(-10, 19, 14, 38, lambda r, g, b: r >= 170 and g >= 100 and r > b + 75)
    twig = patch(10, 6, 24, 17, lambda r, g, b: g > r + 40 and g > b + 6)
    return tail, cap, twig


def review_roost(directory):
    """Check what reached the screen, independently of the submitted quad count."""
    folder = directory / "files/journey"
    picked = {f"files/journey/{p.name}": p.read_bytes() for p in folder.iterdir()
              if p.suffix == ".tsv" or p.name.endswith("-homeward.png") or "-loft-" in p.name}
    for name, (boards, x, y) in check_roost(picked).items():
        from PIL import Image
        with Image.open(io.BytesIO(picked[name])) as frame:
            tail, cap, twig = roof_marks(frame, name, x, y)
            present = tail >= 6 and cap >= 8 and twig >= 3
            require(present == (boards >= 3), ("Unexpected red kite pixels", name, tail, cap, twig))


def review_supper(picked):
    """A saved catch, its cold return and a separate, paid trip to Sedge."""
    from river_captures import check_bankwatch

    check_bankwatch(picked)
    by_trip = {}
    for path, data in picked.items():
        if not path.endswith(".tsv"):
            continue
        require(re.fullmatch(r"files/journey/fish-\d+\.tsv", path), ("unexpected fishing trace", path))
        events = [row.split("\t", 7)[-1] for row in data.decode().splitlines()[1:]]
        markers = [event for event in events if event.startswith(("VPC1 and rendered ", "complete reopened=",
                   "accepted ", "cast at post", "caught at post", "manual save verified"))]
        for trip, expected in (
            ("post", ["cast at post", "caught at post"]),
            ("cast", ["VPC1 and rendered seed=12 profile=0 terrain=4 reopened=false",
                      "accepted Reel +1 Lumen", "accepted Cook +125C = 125", "manual save verified",
                      "complete reopened=false"]),
            ("reopen", ["VPC1 and rendered seed=12 profile=0 terrain=4 reopened=true", "complete reopened=true"]),
        ):
            if markers == expected:
                require(trip not in by_trip, ("duplicate fishing session", trip))
                by_trip[trip] = path
                break
        else:
            raise ValueError(("unrecognized fishing transaction", path))
    require(set(by_trip) == {"post", "cast", "reopen"}, "missing fishing session")
    require(by_trip["post"][:-4] + "-post-flag.png" in picked, "unrelated post trace")


def review_flight(directory, receipts):
    # Each route appends its cold return to the original log. Never let a
    # save or screenshot from another slot stand in for either leg.
    stages = {
        "reliquary": (("lift", "chandelier", "brake", "resume"), ()),
        "nightjar": (("roost", "flight"), ("return-flight", "stride", "stride-next")),
        "kilnwing": (("hearth", "kestrel", "flight"), ()),
    }
    require(set(receipts) == {f"files/journey/{route}.tsv" for route in stages}, ("flight", receipts))
    folder = directory / "files/journey"
    for route, (outbound, returning) in stages.items():
        rows = (folder / f"{route}.tsv").read_text().splitlines()
        if route == "kilnwing":
            check_kestrel((folder / "kilnwing.tsv").read_bytes())
        require(rows[0].split() == "uptime_ms tick x y lumen event".split(), (route, "header"))
        events = [row.split("\t")[-1] for row in rows[1:]]
        starts = [i for i, event in enumerate(events) if event.startswith("field=")]
        require(len(starts) == 2 and events[starts[0]].endswith(" cold=false") and
                events[starts[1]].endswith(" cold=true"), (route, "field sessions"))
        for leg, run, expected in (
            ("", events[starts[0]:starts[1]], (*outbound, "landing", "saved")),
            ("Return", events[starts[1]:], ("reopened", *returning)),
        ):
            require(run.count("landing, unchanged stock") == 1, (route, leg, "landing"))
            captures = [event for event in run if event.startswith("image ")]
            require(captures == [f"image {route}-{stage}.png" for stage in expected],
                    (route, leg, captures))
            if not leg:
                require("manual save verified" in run and
                        run.index(captures[-2]) < run.index("manual save verified") < run.index(captures[-1]),
                        (route, "save between landing and saved captures"))
                if route == "reliquary":
                    glow = [re.fullmatch(r"CHN1_VISIBLE rect=.+ turquoise=(\d+)", event) for event in run]
                    require(any(hit and int(hit[1]) >= 8 for hit in glow) and
                            any(event.startswith("CHN1_DRAW_PASS seed=142 floor=76 stage=1 lumen=4 ")
                                for event in run), (route, "lit chandelier"))
            for slot in {"reliquary": (), "nightjar": ("one",), "kilnwing": ("one", "two")}[route]:
                require(run.count(f"slot {slot} unchanged") == 1, (route, leg, slot))
            report = folder / f"night{route.capitalize()}{leg}.json"
            lumen = json.loads(report.read_bytes())["renderer_backend"]["lumen"]
            require(lumen["proven_direct_vulkan"] is True and lumen["dropped_critical_quads"] == 0,
                    (route, leg, "Vulkan"))

def review(directory, lane, head, tree, witchlight=False):
    from PIL import Image
    source = (directory / "source.txt").read_text().splitlines()
    merge, built_tree, _, built_head = source[0].split()
    require(built_head == head and built_tree == tree == source[1], (lane,"source mismatch"))
    manifest = (directory / "captures.sha256").read_text().splitlines()
    files = set()
    images = set()
    references = []
    receipts = []
    slots = []
    sides = set()
    for line in manifest:
        expected,name = line.split("  ",1)
        require(re.fullmatch(r"files/(?:(?:create|switch)-[\w.-]+|journey/[\w.-]+)\.(png|txt|tsv|json)",name)
                and name not in files,(lane,name))
        files.add(name)
        path = directory / name
        require(path.resolve().is_relative_to((directory/"files").resolve()), name)
        data = path.read_bytes()
        require(hashlib.sha256(data).hexdigest()==expected,(lane,name,"hash"))
        if name.endswith(".png"):
            check_image(data,name)
            with Image.open(io.BytesIO(data)) as image:
                image.load()
                sides.add(image.size)
                require(min(image.size)>=200 and max(image.size)<=4096, (name,image.size))
                require(any(hi-lo>10 for lo,hi in image.getextrema()[:3]),(name,"blank"))
            images.add(name)
        elif name.endswith(".json"):
            json.loads(data)
        elif name.endswith(".tsv"):
            text = data.decode()
            require("C:\\Users" not in text and "/home/" not in text, (name,"host path"))
            rows = text.splitlines()
            if name.startswith("files/journey/"):
                for row in rows[1:]:
                    event = row.split("\t")[-1]
                    if event=="manual save verified":
                        receipts.append(name)
                    if event.startswith("image "):
                        ref = event[6:]
                        require(ref.startswith(path.stem+"-"),(name,ref))
                        references.append("files/journey/"+ref)
            if name.startswith("files/switch-watershed-") and "manual save verified" in rows[0]:
                require(len(rows)==2 and rows[1].endswith("\tyes"),name)
                slots.append(rows[1].split("\t")[0])
                receipts.append(name)
    require(len(receipts)==len(set(receipts))==EXPECTED[lane],(lane,receipts))
    require(len(slots)==len(set(slots)),(lane,slots))
    journey = {x for x in images if x.startswith("files/journey/")}
    require(set(references)==journey and len(references)==len(journey),(lane,journey^set(references)))
    require(files == {p.relative_to(directory).as_posix() for p in (directory/"files").rglob("*") if p.is_file()},
            (lane,"foreign file"))
    if lane=="flight":
        review_flight(directory, receipts)
    if lane=="classic" and json.loads((directory/"fenwalk.json").read_text()).get("version_code",0) >= 30045:
        require("files/create-map-guide.png" in images, "Guide menu")
        require("session-guide-stop-follow-without-map-edit" in (directory/"thumbs.log").read_text(), "Guide toggle")
    if lane=="classic" and json.loads((directory/"fenwalk.json").read_text()).get("version_code",0) >= 30046:
        pages = {hashlib.sha256((directory/"files"/f"create-{page}.png").read_bytes()).digest()
                 for page in ("pack", "gear", "recipes")}
        require(len(pages)==3, "Repeated Pack tab capture")
    if lane=="upgrade":
        before = (directory/"prior.sha256").read_bytes()
        require(before==(directory/"retained.sha256").read_bytes() and len(set(before.splitlines()))==3,
                "QA upgrade slots")
        require((directory/"continued.sha256").read_bytes().splitlines()[0]!=before.splitlines()[0],
                "QA upgrade continuation")
    if lane=="reeds":
        require(set(slots)=={"9","36","86"},slots)
        require("persisted-cut--186--21-moss-1" in (directory/"cold.log").read_text(),"missing reopen")
        trace = "\n".join(p.read_text() for p in (directory/"files/journey").glob("*.tsv"))
        for anchor in ("-186,-21","-142,-28"):
            require(trace.count("harvested="+anchor+" moss=0->1 remedy=107")==1,anchor)
    if witchlight and lane in {"supper", "lodge", "bloom", "rot", "aurora", "salvage", "bells"}:
        require("files/create-opening.png" in images, (lane, "opening"))
    if lane in {"bloom", "rot"}:
        boss, remedy, mask, path, ending = ((7, 97, 895, 1, "NULLBLOOM") if lane == "bloom"
                                            else (8, 98, 959, 2, "GILDED_ROT"))
        logs = list((directory / "files/journey").glob("*.tsv"))
        require(len(logs) == 2, (lane, "two sessions"))
        runs = [log.read_text().splitlines() for log in logs]
        expedition = [lines for lines in runs if any("checkpoint homecoming " in line for line in lines)]
        require(len(expedition) == 1, (lane, "one homecoming"))
        checkpoints = {}
        for lines in runs:
            for line in lines:
                event = line.split("\t")[-1]
                if event.startswith("checkpoint "):
                    stage = event.split()[1]
                    require(stage not in checkpoints, (lane, stage, "duplicate"))
                    checkpoints[stage] = event
                    require(any(n.endswith(f"-nightfall-{stage}.png") for n in journey), (lane, stage))
        earned = [int(x[5:]) for x in checkpoints if x.startswith("seal-")]
        require(earned == [boss, 1, 2, 3, 4, 6, 9, 5, 10], (lane, earned))
        require(all("checkpoint reopened " not in row for row in expedition[0]), (lane, "cold return"))
        for stage in ("seal-10", "homecoming", "reopened"):
            require(checkpoints[stage].endswith(f"mask={mask} seals=7 blight={path} ending={ending}"),
                    (lane, stage, "wrong outcome"))
        if lane == "bloom":
            require("column=317 wall=1 use=84 " in checkpoints["passage"], "eastward wall")
            require("column=317 " in checkpoints["excavated"], "cut from the shaft")
            require("column=318 " in checkpoints["seal-10"], "Oracle alcove")
        if witchlight:
            require(f" action={remedy} " in checkpoints["garden"], (lane, "recipe"))
            require(f" remedy={remedy} " in checkpoints["brewed"], (lane, "payment"))
            order = list(checkpoints)
            require(order.index("seam") < order.index("garden") < order.index("brewed") <
                    order.index(f"warning-{boss}"), (lane, "preparation order"))
    if lane == "bells":
        trips = [p.read_text() for p in (directory / "files/journey").glob("bell-*.tsv")]
        require(len(trips) == 2, "two bell sessions")
        for cold in ("true", "false"):
            require(any(f"complete seed=142 reopened={cold}" in log and
                        f"upper gust gained at least 12 rows reopened={cold}" in log and
                        "VPC1 CRCs=ok seed=142 terrain=4" in log for log in trips), ("bells", cold))
        for remaining in (0, 1):
            require(sum(log.count(f"paid vane remaining={remaining}") for log in trips) == 1, remaining)
    if lane in {"aurora", "salvage"}:
        seed, actions = ((122, ["Net +2 Lumen"]) if lane == "aurora"
                         else (117, ["Reel +1 Lumen", "Haul +1 Cu ore"]))
        events = [p.read_text().splitlines() for p in
                  (directory / "files/journey").glob(f"coast-{seed}-*.tsv")]
        require(len(events) == 2, (lane, "two shore visits"))
        for cold in ("true", "false"):
            session = [lines for lines in events if any(
                line.endswith(f"complete seed={seed} reopened={cold}") for line in lines)]
            require(len(session) == 1, (lane, cold))
            catches = [line.split("\t")[-1] for line in session[0]
                       if line.split("\t")[-1].startswith("accepted ")]
            expected = [] if cold == "true" else ["accepted " + a for a in actions]
            require(catches == expected, (lane, catches))
    if lane=="supper":
        review_supper({name: (directory / name).read_bytes() for name in files
                       if name.startswith("files/journey/")})
    if lane=="lodge":
        twin=(directory/"untouched.sha256").read_bytes()
        require(twin.split()[0]!=hashlib.sha256(b"").hexdigest().encode(),"empty sibling")
        for leg in ("grove","camp","homecheck"):
            require(twin==(directory/(leg+".sha256")).read_bytes(),("changed sibling",leg))
        trace="\n".join(p.read_text() for p in (directory/"files/journey").glob("*.tsv"))
        require(trace.count("seed=2047400137 size=0 terrain=4")==3,"lodge identity")
        review_roost(directory)
        for stage in ("axe","down","bronze","shelter","breach","restored"):
            require(any(f"-{stage}.png" in name for name in journey),stage)
        if witchlight:
            for stage in ("empty", "full", "restored", "returned"):
                require(any(n.endswith(f"-loft-{stage}.png") for n in journey), ("loft", stage))
    if lane=="pool":
        require(set(slots)=={"22001","22195","22236"},slots)
        if (directory/"files/switch-river-before.json").exists():
            reports=[json.loads((directory/f"files/switch-river-{stage}.json").read_bytes()) for stage in ("before","after")]
            for report in reports:
                require(report["game_commit"]==merge and report["snapshot_stage"]=="pre_picker_immutable","report source")
                require(report["engine_commit"]=="2fd856309ec4ab59da8cbd4d62896404790d1c62","upstream")
            before,after=[report["world"] for report in reports]
            require(before["world_id"]==after["world_id"] and after["terrain_profile"]==4,"report identity")
            for key in ("ticks","terrain_epoch","reused","light_nodes","flow_cells"):
                require(after[key]>before[key],("inactive adapter",key))
        masses=[]
        for name in ("pool","cold"):
            match=re.search(r"pool-mass-([1-9][0-9]*)-below-([1-9][0-9]*)",(directory/(name+".log")).read_text())
            require(match,"missing downstream water "+name)
            masses.append(int(match[1]))
        require(masses[0]==masses[1],"water balance")
        for tag in ("roof","first","runoff"):
            require(any(f"-spill-{tag}." in k for k in journey),tag)
    if lane=="overdrive":
        require("overdrive-persisted-" in (directory/"cold.log").read_text(), "missing cold return")
        require(all("files/switch-overdrive-"+tag+".png" in images for tag in ("mined","reticle","placed")), "missing transfer")
        require(all((directory/f"files/switch-watershed-{i}.tsv").read_text().splitlines()[1].split("\t")[1]=="4" for i in range(1,4)), "wrong profile")
        require(re.search(r"RiverStrip.*v7 requests=.* reused=[1-9]", (directory/"strip.log").read_text()), "inactive cache")
    if lane in {"watershed","horizon","overdrive"}:
        require(set(slots)=={"918812830","-1920078143","56647743"},slots)
    return dict(lane=lane, merge=merge, head=head, tree=tree, files=len(files),
                images=len(images), journey_images=len(journey), saves=len(receipts),
                dimensions=" ".join(f"{x}x{y}" for x,y in sorted(sides)))

def main(args):
    witchlight = args[:1] == ["--witchlight"]
    head, tree, dest, *paths = args[1:] if witchlight else args
    rows = []
    for arg in paths:
        lane,folder = arg.split("=",1)
        require(lane in EXPECTED and all(x["lane"]!=lane for x in rows),lane)
        row = review(Path(folder),lane,head,tree,witchlight)
        print(lane,row["images"],row["journey_images"],row["saves"])
        rows.append(row)
    require(len({r["merge"] for r in rows})==1,"mixed merges")
    with Path(dest).open("w",encoding="utf8",newline="") as f:
        table=csv.DictWriter(f,fieldnames=rows[0].keys(),lineterminator="\n")
        table.writeheader()
        table.writerows(rows)

if __name__=="__main__":
    main(sys.argv[1:])
