"""Verify Android guest captures and copy only test evidence to the CI artifact."""
from hashlib import sha256
import json
from pathlib import Path
import re
import sys
import tarfile
import zlib


def check_image(data, name):
    if not data.startswith(b"\x89PNG\r\n\x1a\n"):
        raise ValueError(f"Not PNG: {name}")
    pos = 8
    tags = set()
    while pos + 12 <= len(data):
        end = pos + 8 + int.from_bytes(data[pos:pos + 4], "big")
        tag = data[pos + 4:pos + 8]
        tags.add(tag)
        if end + 4 > len(data) or zlib.crc32(data[pos + 4:end]) != int.from_bytes(data[end:end + 4], "big"):
            raise ValueError(f"Damaged PNG chunk in {name}")
        pos = end + 4
        if tag == b"IEND" and pos == len(data) and {b"IHDR", b"IDAT"} <= tags:
            return
    raise ValueError(f"Truncated PNG: {name}")


def check_arcfall(data):
    """Require every phase on the same measured jump, even on a slow guest."""
    lines = data.decode("utf-8").splitlines()
    if not lines or lines[0].split() != "jump elapsed_ms tick seed x y grounded hero_slot".split():
        raise ValueError("Missing Arcfall trace header")
    attempt = 0
    for row in lines[1:]:
        jump, elapsed, tick, seed, x, y, grounded, slot = row.split("\t")
        jump, elapsed, tick, slot = map(int, (jump, elapsed, tick, slot))
        x, y = float(x), float(y)
        if seed != "142" or grounded not in ("true", "false"):
            raise ValueError("Unexpected Arcfall world or footing")
        if jump != attempt:
            if jump != attempt + 1 or jump > 3 or grounded != "true" or not 12 <= slot <= 17:
                raise ValueError("Arcfall must start on the ground")
            attempt, start_x, start_y = jump, x, y
            last_tick, last_time, phase, height = -1, 0, 0, 0
        if not attempt or tick <= last_tick or elapsed < last_time or not abs(x - start_x) < .02:
            raise ValueError("Discontinuous Arcfall samples")
        last_tick, last_time = tick, elapsed
        if grounded == "false":
            height = max(height, start_y - y)
            if phase == 0 and 84 <= slot <= 86 and y < start_y:
                phase = 1
            elif phase == 1 and 88 <= slot <= 90:
                phase = 2
        elif abs(y - start_y) < .15:
            if phase == 2 and 91 <= slot <= 93:
                phase = 3
            elif phase == 3 and 12 <= slot <= 17 and height > 1:
                phase = 4
    if not attempt or phase != 4:
        raise ValueError("Missing Arcfall rise, fall, landing or settled idle")


def check_kestrel(data):
    """Require an actual heated-column pose before the ordinary east sail."""
    rows = [line.split("\t") for line in data.decode("utf-8").splitlines()]
    def one(prefix):
        found = [(i, r) for i, r in enumerate(rows) if len(r) == 6 and r[5].startswith(prefix)]
        if len(found) != 1:
            raise ValueError(f"Expected one Kilnwing event {prefix}")
        return found[0]
    a, lift = one("Kestrel lift heroSlot=")
    b, sail = one("open sail heroSlot=")
    c, receipt = one("KESTREL_DRAW_PASS ")
    if not (a < b < c and int(lift[1]) < int(sail[1]) < int(receipt[1]) and
            all(37 <= float(r[2]) < 38 and r[4] == "0" for r in (lift, sail)) and
            -6.35 < float(lift[3]) + .72 <= -3 and -7.35 <= float(sail[3]) + .72 < -6.1 and
            38 <= float(receipt[2]) < 39 and abs(float(receipt[3]) + .72 + 6) < .085):
        raise ValueError("Discontinuous Kilnwing ascent, glide or landing")
    rise = re.fullmatch(r"Kestrel lift heroSlot=(31[6-9])", lift[5])
    coast = re.fullmatch(r"open sail heroSlot=(4[2-5])", sail[5])
    if not rise or not coast or receipt[5] != (
            f"KESTREL_DRAW_PASS seed=21 column=37 lift={rise[1]} sail={coast[1]}"):
        raise ValueError("Mismatched Kestrel or ordinary sail evidence")


def check_mycelith(picked):
    """Bind the keeper, both Lacewing frames and the saved harvest to one visit."""
    witness = b"MYCELITH_DRAW_PASS seed=142 host=-19,44 lamp=-18,43"
    traces = [n for n, data in picked.items() if n.endswith(".tsv") and witness in data]
    if len(traces) != 1 or not re.fullmatch(r"files/journey/[0-9]+\.tsv", traces[0]):
        raise ValueError("Expected one Mycelith visit")
    trace = traces[0]
    stem = trace.removesuffix(".tsv")
    events = [r.split("\t", 5)[-1] for r in picked[trace].decode().splitlines() if "\tnightfall\t" in r]
    last = -1
    for prefix in ("VELVETDEEP_DRAW_PASS seed=142 host=-19,44 lamp=-18,43", witness.decode(),
                   "mycelith", "MYCELITH_VISIBLE ", "lacewing", "lacewing-next", "LACEWING_VISIBLE ",
                   "SHEARLIGHT_HARVEST_PASS seed=142 receiver=-22,44 "):
        if prefix in ("mycelith", "lacewing", "lacewing-next"):
            name = f"{stem}-nightfall-{prefix}.png"
            if not picked.get(name):
                raise ValueError(f"Missing {name}")
            prefix = "image " + Path(name).name
        hits = [i for i, row in enumerate(events) if row.startswith(prefix)]
        if len(hits) != 1 or hits[0] <= last:
            raise ValueError(f"Missing, duplicate or misplaced {prefix}")
        last = hits[0]
        if prefix == "MYCELITH_VISIBLE ":
            counts = re.fullmatch(r"MYCELITH_VISIBLE seed=142 cap=(\d+) shade=(\d+) coat=(\d+) area=Rect\(.+\)", events[last])
            if not counts or any(int(x) < minimum for x, minimum in zip(counts.groups(), (9, 5, 4))):
                raise ValueError("Missing Mycelith cap, shade or coat")


def check_understory(picked):
    """Bind the three ordered screenshots to one live, paid journey."""
    receipt = "UND1_DRAW_PASS seed=142 floor=42,17 lamp=44,16 cut=43,17 stone=12,13 lumen=1,0"
    traces = [(name, data) for name, data in picked.items() if name.endswith(".tsv")
              and receipt.encode() in data]
    if len(traces) != 1:
        raise ValueError("Missing unique Understory mining record")
    filename, data = traces[0]
    stem = filename.removesuffix(".tsv")
    if not re.fullmatch(r"files/journey/[0-9]+", stem):
        raise ValueError("Unexpected Understory trace name")
    lines = data.decode("utf-8").splitlines()
    if lines[0].split() != "uptime_ms tick x y leg event".split():
        raise ValueError("Unexpected Understory trace header")
    events = []
    prior = -1
    for row in lines[1:]:
        clock, tick, _, _, leg, event = row.split("\t", 5)
        if int(clock) < prior or leg != "nightfall":
            raise ValueError("Understory event order")
        prior = int(clock)
        if event.startswith(("UND1_VISIBLE ", "DIP1_WEST ", "THIMBLEWICK_VISIBLE ", "THIMBLEWICK_JOURNAL ", "THIMBLEWICK_PAUSE ", "image ", "UND1_DRAW_PASS ")):
            events.append((int(tick), event))
    if len(events) != 16 or events[-1][1] != receipt:
        raise ValueError("Incomplete Understory sequence")
    digests = set()
    last_tick = -1
    for i, (state, side) in enumerate((("dim", 1), ("lit", 1), ("cut", -1))):
        key = f"{stem}-nightfall-understory-{state}.png"
        group = events[4*i:4*i+4]
        if group[0][0] <= last_tick or not group[0][0] <= group[1][0] <= group[2][0] <= group[3][0]:
            raise ValueError("Reused or reversed Understory frame")
        last_tick = group[3][0]
        labels = [event for _, event in group]
        west = re.fullmatch(rf"DIP1_WEST state={state} ribs=([1-9][0-9]{{0,6}})", labels[2])
        if not west or int(west[1]) < 8:
            raise ValueError(f"Missing west bracket during {state}")
        threads = re.fullmatch(
            rf"THIMBLEWICK_VISIBLE state={state} west=([1-9][0-9]{{0,6}}) east=(0|[1-9][0-9]{{0,6}})", labels[3])
        if not threads or int(threads[1]) < 6 or (int(threads[2]) != 0 if state == "cut" else int(threads[2]) < 6):
            raise ValueError(f"Missing resident change during {state}")
        if (f"image {Path(key).name}" not in labels or key not in picked or
                not any(label.startswith(f"UND1_VISIBLE state={state} dir={side} ") for label in labels)):
            raise ValueError(f"Missing Understory {state} witness")
        digests.add(sha256(picked[key]).digest())
    plate = f"{stem}-nightfall-thimblewick.png"
    marks = re.fullmatch(r"THIMBLEWICK_JOURNAL west=Mallow east=absent mint=([1-9][0-9]{0,6}) brick=([1-9][0-9]{0,6}) eastBrick=0 rubble=([1-9][0-9]{0,6})",
                         events[13][1])
    if (not last_tick < events[12][0] <= events[13][0] < events[14][0]
            or events[12][1] != f"image {Path(plate).name}" or plate not in picked
            or not marks or min(int(marks[1]), int(marks[2]), int(marks[3])) < 6):
        raise ValueError("Missing the post-save Thimblewick journal")
    pause = re.fullmatch(r"THIMBLEWICK_PAUSE west=Mallow plate=Rect\(([0-9]+), ([0-9]+) - ([0-9]+), ([0-9]+)\)",
                         events[14][1])
    if not pause or events[14][0] > events[15][0]:
        raise ValueError("Missing Pause journal visit or return")
    left, top, right, bottom = map(int, pause.groups())
    if right - left < 108 or bottom - top < 32:
        raise ValueError("Clipped Pause journal illustration")
    digests.add(sha256(picked[plate]).digest())
    if len(digests) != 4:
        raise ValueError("Reused Understory screenshot")


def check_bankwatch(picked):
    """Bind the pennant at home to a round trip and a paid catch in the same guest."""
    reports = set()
    identity = None
    for name in ("nightFishing", "nightFishReopen", "nightBankwatch"):
        raw = picked.get(f"files/journey/{name}.json")
        if not raw or raw in reports:
            raise ValueError("Missing or reused Supper diagnostics")
        reports.add(raw)
        try:
            report = json.loads(raw)
            current = (report["git_short_sha"], report["app_version"], report["build_flavor"])
            lumen = report["renderer_backend"]["lumen"]
            count = lumen["actual_presents_accepted"]
            dropped = lumen["dropped_critical_quads"]
            direct = lumen["proven_direct_vulkan"] is True and lumen["active_backend"] == "DIRECT_VULKAN"
        except (KeyError, TypeError, ValueError) as exc:
            raise ValueError(f"Invalid {name} diagnostics") from exc
        if not all(isinstance(v, str) and v.strip() for v in current) or (identity and identity != current):
            raise ValueError("Mixed Supper builds")
        identity = current
        if name == "nightBankwatch" and (not direct or type(count) is not int or count <= 0
                                        or type(dropped) is not int or dropped != 0):
            raise ValueError("No complete Vulkan presentation at the fishing post")
    subset = {path: data for path, data in picked.items() if "-post-" in path and path.endswith(".png")}
    root, = {name.rsplit("-post-", 1)[0] for name in subset}
    pictures = [root + "-post-" + phase + ".png" for phase in ("idle", "flag", "catch")]
    if (not re.fullmatch(r"files/journey/fish-\d+", root) or set(subset) != set(pictures)
            or len({sha256(data).digest() for data in subset.values()}) != 3):
        raise ValueError("Missing or reused fishing post images")
    key = root + ".tsv"
    events = []
    if key not in picked:
        raise ValueError("Missing fishing post touch trace")
    rows = picked[key].decode().splitlines()[1:]
    controls = []
    previous = -1
    for line in rows:
        _, tick, x, y, moss, lumen, stage, message = line.split("\t", 7)
        if stage != "post" or int(tick) < previous:
            raise ValueError("Mixed or reordered fishing post trace")
        previous = int(tick)
        if message.startswith(("flag=", "image ", "cast at post", "caught at post")):
            events.append((int(tick), float(x), float(y), int(moss), int(lumen), message.split(" rect=")[0]))
        # Allow any ordinary route into Fish. From the cast on, require the
        # exact touches and the restored, clickable Trail action at home.
        if message.startswith(("tap Cast line", "tap Trail", "full Trail", "tap Reel")) or (
                controls and message.startswith("tap ")):
            hit = re.fullmatch(r"(.+) Rect\((\d+), (\d+) - (\d+), (\d+)\)", message)
            if not hit or int(hit[2]) >= int(hit[4]) or int(hit[3]) >= int(hit[5]):
                raise ValueError("Missing or empty fishing control bounds")
            controls.append((hit[1], int(tick), float(x), float(y), moss, lumen))
    idle, flag, catch = ["image " + Path(name).name for name in pictures]
    if [row[-1] for row in events] != ["flag=false", idle, "cast at post", "flag=true", "caught at post", flag, catch]:
        raise ValueError("Missing or reordered fishing post actions")
    for i, (tick, x, y, moss, lumen, _) in enumerate(events):
        at = 42 if i in (0, 1, 3) else 46
        if (not at <= x < at + 1 or not 5.19 < y < 5.37
                or (moss, lumen) != ((1, 0) if i < 4 else (0, 1))
                or tick < (events[i-1][0] if i else 0)):
            raise ValueError("Unexpected bank position, tick or transaction")
    if not events[1][0] < events[2][0] < events[3][0] < events[4][0]:
        raise ValueError("Reused bank pose")
    # The renderer can present the caption before the test driver reports
    # the changed inventory. Bound it by the touches and the final HUD read.
    if sum(data.count(b"BANK_HUD_PASS") for path, data in picked.items() if path.endswith(".tsv")) != 1:
        raise ValueError("Missing or repeated fishing post HUD receipt")
    _, tick, x, y, moss, lumen, stage, message = rows[-1].split("\t", 7)
    hud = re.fullmatch(r"BANK_HUD_PASS flag=([1-9][0-9]{0,18}) catch=([1-9][0-9]{0,18}) "
                       r"pick=0 glyphs=16 popup=0 history=1", message)
    if (not hud or stage != "post" or (moss, lumen) != ("0", "1") or not 46 <= float(x) < 47
            or not 5.19 < float(y) < 5.37 or int(tick) < events[-1][0]):
        raise ValueError("Invalid final fishing post HUD or payment")
    if [row[0] for row in controls] != ["tap Cast line", "tap Trail", "tap Trail · Bite E 4",
                                       "full Trail Cut down", "tap Interact · Fish", "tap Reel +1 Lumen"]:
        raise ValueError("Missing or reordered fishing post touches")
    for i, (_, _, x, y, moss, lumen) in enumerate(controls):
        at = 42 if i in (2, 3) else 46
        if not at <= x < at + 1 or not 5.19 < y < 5.37 or (moss, lumen) != ("1", "0"):
            raise ValueError("Unexpected fishing control position or early payment")
    cast, trail, bearing, full, interact, reel = (row[1] for row in controls)
    flag_tick, catch_tick = map(int, hud.groups())
    if not (events[2][0] <= trail < events[3][0] <= bearing < full < interact < reel and flag_tick <= bearing):
        raise ValueError("Missing Trail handoff between the pennant and the return to Fish")
    if not (events[1][0] <= cast <= events[2][0] and events[3][0] <= reel <= events[4][0]
            and cast <= flag_tick <= reel <= catch_tick <= int(tick) and flag_tick < catch_tick):
        raise ValueError("Fishing post HUD outside the witnessed cast")


def check_homeward(picked):
    """Two touch returns to the same home, each with its own journal and map."""
    destinations = []
    for leg in ("camp", "homecheck"):
        images = [n for n in picked if n.endswith(f"-{leg}-homeward.png")]
        if len(images) != 1:
            raise ValueError(f"Missing or duplicate {leg} journal")
        journal = images[0]
        chart = journal.removesuffix("homeward.png") + "home-bearing.png"
        trace = journal.removesuffix(f"-{leg}-homeward.png") + ".tsv"
        if chart not in picked or picked[journal] == picked[chart] or trace not in picked:
            raise ValueError(f"Missing or repeated {leg} home bearing")
        lines = [line.split("\t", 5)[-1] for line in picked[trace].decode().splitlines()
                 if f"\t{leg}\t" in line]
        first = "image " + Path(journal).name
        second = "image " + Path(chart).name
        targets = [(i, row.split(" ", 1)[1]) for i, row in enumerate(lines)
                   if re.fullmatch(r"HOMEWARD_TOUCH_PASS -?\d+, -?\d+", row)]
        if len(targets) != 1 or not lines.index(first) < lines.index(second) < targets[0][0]:
            raise ValueError(f"Missing or unordered home guidance for {leg}")
        destinations.append(targets[0][1])
    if destinations[0] != destinations[1]:
        raise ValueError("Home bearing changed on reopen")


def check_roost(picked):
    """Bind the six roof observations to the two independent Moonfir saves."""
    stages = {
        "camp": (("empty", 0), ("one", 1), ("full", 4)),
        "homecheck": (("restored", 4), ("three", 3), ("returned", 0)),
    }
    frames = {}
    seen = set()
    for leg, changes in stages.items():
        journals = [name for name in picked if name.endswith(f"-{leg}-homeward.png")]
        if len(journals) != 1:
            raise ValueError(f"Missing {leg} return")
        root = journals[0].removesuffix(f"-{leg}-homeward.png")
        if not re.fullmatch(r"files/journey/\d+", root) or root in seen or root + ".tsv" not in picked:
            raise ValueError("Reused or invalid Moonfir visit")
        seen.add(root)
        rows = [line.split("\t", 5) for line in picked[root + ".tsv"].decode().splitlines()
                if f"\t{leg}\t" in line]
        events = [row for row in rows if row[-1].startswith(("state loft-", "GABLE_TOUCH_PASS "))
                  or (row[-1].startswith("image ") and "-loft-" in row[-1])]
        if len(events) != 3 * len(changes) or sum(row[-1] == "manual save verified" for row in rows) != 1:
            raise ValueError(f"Missing or repeated {leg} loft evidence")
        previous = -1
        for i, (stage, boards) in enumerate(changes):
            photo = f"{root}-{leg}-loft-{stage}.png"
            state, image, receipt = events[3*i:3*i+3]
            if not (state[-1].startswith(f"state loft-{stage} ") and f"{boards} of 6" in state[-1]
                    and f"Carrying {4-boards} wood" in state[-1] and f"Stored {boards}" in state[-1]
                    and image[-1] == "image " + Path(photo).name and photo in picked):
                raise ValueError(f"Lost loft balance or image at {stage}")
            match = re.fullmatch(fr"GABLE_TOUCH_PASS loft-{stage} boards={boards} quads=(\d+)", receipt[-1])
            if not match or not (60 <= int(match[1]) <= 96 if boards >= 3 else int(match[1]) == 0):
                raise ValueError(f"Wrong roost submission at {stage}")
            ticks = [int(row[1]) for row in (state, image, receipt)]
            x, y = map(float, image[2:4])
            if not (previous < ticks[0] <= ticks[1] <= ticks[2] and 294 <= x < 295 and 6.27 < y < 6.29
                    and state[2:5] == image[2:5] == receipt[2:5]):
                raise ValueError(f"Changed roof or stale frame at {stage}")
            previous = ticks[2]
            frames[photo] = (boards, x, y)
        if rows.index(events[-1]) >= next(i for i, row in enumerate(rows) if row[-1] == "manual save verified"):
            raise ValueError(f"Saved before the last loft action in {leg}")
    provided = {name for name in picked if "-loft-" in name and name.endswith(".png")}
    if set(frames) != provided:
        raise ValueError("Unbound loft frames")
    if len({sha256(picked[name]).digest() for name in frames}) != 6:
        raise ValueError("Reused loft screenshot")
    return frames


def collect(archive, root, mode):
    # Android tar includes the private slot files. Never extract arbitrary
    # members, follow links or put that tar under the upload directory.
    picked = {}
    frames = 0
    saves = 0
    with tarfile.open(archive, "r:") as tar:
        for entry in tar:
            name = entry.name
            if not entry.isfile() or not re.fullmatch(
                r"files/(?:(?:create|switch)-[\w.-]+\.(?:txt|png|json|tsv)|journey/[\w.-]+\.(?:png|json|tsv))", name
            ):
                continue
            if name in picked or entry.size > 16 * 1024 * 1024:
                raise ValueError(f"Unexpected capture: {name}")
            data = tar.extractfile(entry).read()
            if name.endswith(".png"):
                check_image(data, name)
                frames += int(name.startswith("files/journey/"))
            elif name.endswith(".json"):
                json.loads(data)
            elif name.endswith(".tsv"):
                saves += data.decode("utf-8").count("manual save verified")
            picked[name] = data
    if not picked:
        raise ValueError("No captures")
    if mode != "failure":
        expected = {"flight": 3, "bells": 1, "aurora": 2, "salvage": 2, "supper": 1, "rot": 2, "bloom": 2, "classic": 2, "lodge": 3, "reeds": 3, "watershed": 3, "displays": 0, "upgrade": 3, "outpost": 7, "full37": 3, "35": 16}[mode]
        if mode == "reeds":
            for event in ("contact","offer","harvest"):
                if sum(name.endswith(f"-reed-{event}.png") for name in picked)!=2:
                    raise ValueError(f"Missing proof of {event} on two banks")
            for key in ("1-cut.txt","2-cut.txt","to-cold.png","after-cold.png"):
                if f"files/switch-watershed-{key}" not in picked:
                    raise ValueError(f"Missing reed witness {key}")
            for slot in range(1,4):
                for frame in range(10):
                    if f"files/switch-watershed-{slot}-bank-{frame}.png" not in picked:
                        raise ValueError(f"Missing bank {slot} frame {frame}")
        if mode == "watershed":
            for case in ["1-to-start","2-to-start","3-to-start","1-walk","2-walk","3-walk","1-to-return","to-cold","after-cold"]:
                if f"files/switch-watershed-{case}.png" not in picked:
                    raise ValueError(f"Missing Watershed frame {case}")
        if saves != expected or (mode not in ("watershed","reeds") and frames < expected):
            raise ValueError(f"Expected {expected} saves. Found {saves} saves and {frames} images")
        if mode=="lodge":
            check_homeward(picked)
            check_roost(picked)
            for stage in ("empty","one","full","restored","three","returned"):
                if not any(name.endswith("-loft-"+stage+".png") for name in picked):
                    raise ValueError(f"Missing timber loft witness {stage}")
        if mode=="flight":
            for route, stages in (
                ("reliquary", ("lift","chandelier","brake","resume","landing","saved","reopened")),
                ("nightjar", ("roost","flight","landing","saved","reopened","return-flight","stride","stride-next")),
                ("kilnwing", ("hearth","kestrel","flight","landing","saved","reopened")),
            ):
                prefix = f"files/journey/{route}"
                if picked.get(prefix+".tsv", b"").count(b"manual save verified") != 1:
                    raise ValueError(f"Missing manual save for {route}")
                if route=="reliquary" and b"CHN1_VISIBLE rect=" not in picked[prefix+".tsv"]:
                    raise ValueError("Missing the lit crystal pixel measurement")
                if route=="reliquary" and b"CHN1_DRAW_PASS seed=142 floor=76 stage=1 lumen=4 " not in picked[prefix+".tsv"]:
                    raise ValueError("Missing the live lamp-lit cave at the foot of the lift")
                for stage in stages:
                    if f"{prefix}-{stage}.png" not in picked:
                        raise ValueError(f"Missing {route} witness {stage}")
                if route in ("nightjar", "kilnwing"):
                    trace = picked[prefix+".tsv"]
                    sails = re.findall(rb"open sail heroSlot=(4[2-5])$", trace, re.M)
                    if len(sails) != (4 if route=="nightjar" else 1):
                        raise ValueError(f"Missing accepted glide poses for {route}")
                    if route=="kilnwing":
                        check_kestrel(trace)
                    if route=="nightjar":
                        steps = re.findall(rb"stride(?:-next)? heroSlot=(1[89]|2[0-9])$", trace, re.M)
                        if len(steps)!=2 or steps[0]==steps[1] or not all(
                            re.search(event+rb" heroSlot=1[2-7]$", trace, re.M)
                            for event in (b"roost idle", b"stride stopped")
                        ):
                            raise ValueError("Missing walk and rest transitions")
                for leg in ("", "Return"):
                    report = f"files/journey/night{route.capitalize()}{leg}.json"
                    backend = json.loads(picked[report])["renderer_backend"]["lumen"]
                    if backend["proven_direct_vulkan"] is not True or backend["dropped_critical_quads"] != 0:
                        raise ValueError(f"Lost Vulkan or HUD evidence for {report}")
        if mode=="bells":
            check_arcfall(picked["files/journey/arcfall.tsv"])
            if not any(name.endswith(".tsv") and b"SUN1_VISIBLE rect=" in data for name, data in picked.items()):
                raise ValueError("Missing lit Hollow Sun pointer")
            if not any(name.endswith(".tsv") and b"SPORELIGHT_VISIBLE seed=142 hosts=2 gillPixels=" in data and
                       b"WHL1_VISIBLE rect=" in data for name,data in picked.items()):
                raise ValueError("Missing living brackets beside the whale")
            if not any(name.endswith(".tsv") and b"WHL1_VISIBLE rect=" in data for name, data in picked.items()):
                raise ValueError("Missing Whalefall cue")
            if not any(name.endswith(".tsv") and (b"FORD_DRAW_PASS seed=38 stage=5 heroSlot=136" in data or
                       b"FORD_DRAW_PASS seed=38 stage=5 heroSlot=137" in data) for name,data in picked.items()):
                raise ValueError("Missing the wading pose in the opened pan")
            if not any(name.endswith(".tsv") and b"FORD_WALK_PASS seed=38 first=" in data and
                       b"FORD_DRAW_PASS seed=38 stage=5 heroSlot=" in data and b"SIL1_VISIBLE rect=" in data
                       for name,data in picked.items()):
                raise ValueError("Missing live stick movement at the wash")
            if not any(name.endswith(".tsv") and b"SIL1_VISIBLE rect=" in data for name, data in picked.items()):
                raise ValueError("Missing Siltbell gem")
            if not any(name.endswith(".tsv") and b"LACEWING_VISIBLE " in data for name,data in picked.items()):
                raise ValueError("Missing paired Lacewing captures")
            if not any(name.endswith(".tsv") and b"CHR1_READY seed=142 " in data and
                       b"CHR1_VISIBLE rect=" in data for name, data in picked.items()):
                raise ValueError("Missing the live light and the stained rose in Chorusglass")
            check_mycelith(picked)
            check_understory(picked)
            for label, stage in (("nightUnderstory","understory-dim"), ("nightUnderstory","understory-lit"),
                                 ("nightUnderstory","understory-cut"), ("nightUnderstory","thimblewick"),
                                 ("nightLacewing","lacewing"), ("nightLacewing","lacewing-next"),
                                 ("nightSiltbell","siltbell"), ("nightHollowSun","hollow-sun"), ("nightBow","bow-return"),
                                 ("nightWhalefall","whalefall"), ("nightWhalefall","lowstep"),
                                 ("nightWhalefall","tallow"), ("nightChorusglass","chorusglass")):
                key = f"files/journey/{label}.json"
                lumen = json.loads(picked[key])["renderer_backend"]["lumen"]
                if not lumen["proven_direct_vulkan"] or lumen["dropped_critical_quads"] != 0:
                    raise ValueError(f"Lost Vulkan or HUD evidence for {label}")
                if not any(n.endswith(f"-nightfall-{stage}.png") for n in picked):
                    raise ValueError(f"Missing capture of {stage}")
            for stage in ("moss", "ground", "braced", "ascent", "landing", "upper", "reward",
                          "returned", "saved", "reopened", "reopened-reward", "returned-cold"):
                if not any(n.endswith(f"-{stage}.png") for n in picked):
                    raise ValueError(f"Missing sky bell witness {stage}")
        if mode in ("aurora", "salvage"):
            casts = ("shoal",) if mode == "aurora" else ("oil", "haul")
            for stage in ("shore", "receipt", "saved", "reopened", "resaved") + tuple(
                    prefix + cast for cast in casts for prefix in ("offer-", "landed-")):
                if not any(name.endswith(f"-{stage}.png") for name in picked):
                    raise ValueError(f"Missing coast witness {stage}")
        if mode=="supper":
            check_bankwatch(picked)
            for stage in ("sapling","mature","pruned","bank","cast","bite-oil","caught-oil",
                          "bite-supper","caught-supper","receipt-coins","receipt-timber","saved",
                          "reopened-coins","reopened-timber"):
                if not any(name.endswith("-"+stage+".png") for name in picked):
                    raise ValueError(f"Missing fishing witness {stage}")
        if mode=="classic":
            for pin in ("pin", "pin-reopened", "guide"):
                if f"files/create-map-{pin}.png" not in picked:
                    raise ValueError(f"Missing map {pin}")
            for stage in ("lanternfen","east-marsh","steppe","windbreak","steppe-reopened"):
                if not any(name.endswith("-"+stage+".png") for name in picked):
                    raise ValueError(f"Missing Classic terrain {stage}")
        if mode in ("bloom","rot"):
            if mode == "bloom":
                for mark in ("passage","excavated"):
                    if not any(name.endswith("-nightfall-"+mark+".png") for name in picked):
                        raise ValueError(f"Missing Oracle passage witness {mark}")
            for mark in ("home","copper","iron","seam","garden","brewed","homecoming","reopened","ending","saved"):
                if not any(name.endswith("-nightfall-"+mark+".png") for name in picked):
                    raise ValueError(f"Missing Ascension witness {mark}")
            for prefix in ("warning","seal"):
                matches={name.split("-nightfall-"+prefix+"-")[-1] for name in picked if "-nightfall-"+prefix+"-" in name}
                if len(matches)!=9:
                    raise ValueError(f"Expected 9 {prefix} records")
        pickers = () if mode in ("classic","flight") else (1,) if mode in ("bloom","rot","supper","aurora","salvage","bells") else range(1,4)
        for index in pickers:
            if f"files/create-{index}.png" not in picked:
                raise ValueError(f"Missing picker {index}")
    for name, data in picked.items():
        target = root / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(data)
    manifest = "".join(f"{sha256(data).hexdigest()}  {name}\n" for name, data in sorted(picked.items()))
    (root / "captures.sha256").write_text(manifest, encoding="utf-8")
    print(f"Verified {len(picked)} files including {frames} journey frames and {saves} saves")


if __name__ == "__main__":
    collect(Path(sys.argv[1]), Path.cwd(), sys.argv[2])
