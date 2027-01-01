"""Black-box footage for the owner-signed candidate on the continuity AVD.

No instrumentation, game storage access, renderer hooks or simulation commands.
Times bound host requests, not the GPU's presentation clock. The images are
consecutive screenshots, not a recording of every presented frame.
"""
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
import json
import os
import re
import struct
import subprocess
import zlib
import time
import xml.etree.ElementTree as ET

from smoke_official_apk import PKG, need, save_capture, stage, xy


def override(adb, key):
    text = adb("shell", "wm", key)
    pattern = r"[1-9]\d*x[1-9]\d*" if key == "size" else r"[1-9]\d*"
    rows = re.findall(rf"(?m)^(Physical|Override) {key}: ({pattern})\s*$", text)
    need([k for k, _ in rows] in (["Physical"], ["Physical", "Override"]),
         f"Unexpected display state: {text}")
    return dict(rows).get("Override", "reset")


@contextmanager
def motion_guest(adb, serial):
    need(os.getenv("GITHUB_ACTIONS") == "true" and os.getenv("RUNNER_ENVIRONMENT") == "github-hosted"
         and serial == "emulator-5554" and adb("shell", "getprop", "ro.kernel.qemu").strip() == "1"
         and adb("shell", "getprop", "ro.build.version.sdk").strip() == "34",
         "Only the disposable production continuity emulator can be resized")
    old = {key: override(adb, key) for key in ("size", "density")}
    setting = "animator_duration_scale"
    prior = adb("shell", "settings", "get", "global", setting).strip()
    need(prior == "null" or re.fullmatch(r"\d+(?:\.\d+)?", prior), "Unexpected animator setting")
    try:
        # First walk on the reduced-motion path used by Android CI.
        adb("shell", "settings", "put", "global", setting, 0)
        yield
    finally:
        try:
            adb("shell", "wm", "size", old["size"])
        finally:
            try:
                adb("shell", "wm", "density", old["density"])
            finally:
                if prior == "null":
                    adb("shell", "settings", "delete", "global", setting)
                else:
                    adb("shell", "settings", "put", "global", setting, prior)


def centre(box):
    l, t, r, b = box
    return (l+r)//2, (t+b)//2


def swipes(box, density):
    l, t, r, b = box
    w, h = r-l, b-t
    radius = min(66*density/160, w*.14, h*.17)  # MobileHud default, clean AVD
    x, y = l+round(.20*w), t+round(.76*h)
    # The linear swipe ramps the floating stick from zero through the
    # dead zone. The second stroke reaches full deflection halfway through.
    for name, fraction, ms in (("walk", .50, 4900), ("run", 1.85, 4200), ("west", -1.35, 4500)):
        yield name, ("swipe", x, y, x+round(fraction*radius), y, ms)


def compositor_png(raw):
    """Android 14 screencap on the little-endian AVD, with no guest PNG encoder."""
    need(len(raw) >= 16, "Truncated screenshot header")
    width, height, fmt, _ = struct.unpack_from("<4I", raw)
    need((width, height) in ((540, 1200), (988, 1024)) and fmt == 1,
         f"Unexpected compositor buffer {width}x{height} format {fmt}")
    stride = 4 * width
    need(len(raw) == 16 + height * stride, "Invalid RGBA payload")
    def chunk(kind, data):
        return (struct.pack(">I", len(data)) + kind + data +
                struct.pack(">I", zlib.crc32(kind + data)))
    rows = b"".join(b"\0" + raw[start:start+stride] for start in range(16, len(raw), stride))
    header = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) +
            chunk(b"IDAT", zlib.compress(rows, 2)) + chunk(b"IEND", b""))


def burst(adb, folder, name, gesture):
    # Sample the compositor concurrently with a single actual pointer.
    # Compress/check PNGs after the gesture to avoid changing the cadence.
    start = time.monotonic_ns()
    def ms():
        return (time.monotonic_ns()-start)//1_000_000
    def touch():
        down = ms()
        adb("shell", "input", "touchscreen", *gesture, limit=15)
        return down, ms()
    with ThreadPoolExecutor(max_workers=1) as worker:
        task = worker.submit(touch)
        frames = []
        # Keep the 32-frame ceiling. Spread samples over the full stroke on
        # fast guests, and never charge host compression to an input interval.
        interval = (gesture[-1]+1100)//31 if gesture[0]=="swipe" else 45
        # A single slow compositor read can span both the entire tap and
        # its tail. Require a sequence even then, within the existing caps.
        minimum = 3 if gesture[0] == "tap" else 2
        while len(frames) < 32 and ms() < 10000:
            begin = ms()
            data = adb("exec-out", "screencap", binary=True, limit=12)
            frames.append((begin, ms(), data))
            if len(frames) >= minimum and task.done() and ms() >= task.result()[1]+850:
                break
            time.sleep(max(0, interval - (ms()-begin))/1000)
        down, up = task.result()
    records = []
    for index, (begin, end, data) in enumerate(frames):
        file = f"{name}-{index:02d}.png"
        records.append(dict(file=file, begin=begin, end=end, **save_capture(folder/file, compositor_png(data))))
    print(f"Motion {name} down {down} up {up} captures "+str([(f["begin"],f["end"]) for f in records]), flush=True)
    need(len({f["sha256"] for f in records}) >= 2, f"Frozen or missing {name} burst")
    need(len(records) >= minimum, f"Too few compositor reads during {name}")
    live = [f for f in records if down <= f["begin"] and f["end"] <= up]
    if name.endswith(("-walk", "-run", "-west")):
        need(len(live) >= 2 and len({f["sha256"] for f in live}) >= 2,
             f"No distinct screenshots during {name}")
    return dict(name=name, gesture=gesture, request_ms=down, completed_ms=up, frames=records)


def transport_marker(version):
    need(version in (93, 115, 116, 117, 118, 119, 120, 121, 122, 123, 124, 125, 126, 127, 128, 129, 130, 131), "Unrecognized PR transport baseline")
    return {93: "WINGOVER", 115: "WAYSIDE", 116: "BOWER", 117: "SORREL", 118: "SQUALL", 119: "HEDGEROW", 120: "HOMEWARD", 121: "WINDFALL", 122: "DIPTYCH", 123: "THIMBLEWICK", 124: "GABLE", 125: "FOXGLOVE", 126: "BUTTONWOOD", 127: "GILLSONG", 128: "SPINDRIFT", 129: "SILKSTEP", 130: "MARQUETRY", 131: "SHUTTLE"}[version] + "_TRANSPORT_PASS screens=2 gestures=6"


def capture_preflight(args, adb, close, open_title, tap_id, settle, wait, stock, inventory, *, version=None):
    """PR-only transport check on the public baseline. No gait or upgrade claim."""
    need(not args.previous and os.getenv("GITHUB_EVENT_NAME") == "pull_request",
         "Capture preflight requires the isolated baseline job")
    marker = transport_marker(version)
    folder = args.out / "baseline-transport"
    folder.mkdir()
    with motion_guest(adb, args.serial):
        for name, size in (("compact", "540x1200"), ("unfolded", "988x1024")):
            close()
            adb("shell", "wm", "size", size)
            adb("shell", "wm", "density", 216)
            time.sleep(2)
            open_title()
            tap_id("awakening_enter")
            settle()
            wait("Equipment · Lark")
            field = xy(wait("Vesperwake world", prefix=True))
            for action, touch in swipes(field, 216):
                shot = burst(adb, folder, f"{name}-{action}", touch)
                (folder / (shot["name"]+".json")).write_text(json.dumps(shot, indent=2), encoding="utf-8")
                need(all((str(f["width"])+"x"+str(f["height"]))==size for f in shot["frames"]),
                     "Unexpected preflight display")
            need(stock()==inventory, "Capture preflight changed inventory")
            close()
    stage(marker)


def parse_diagnostics(lines, version, source, reduced):
    from verify_nightfall_upgrade import version_name_for_code

    version_name = re.escape(version_name_for_code(version))
    text = " ".join(" ".join(lines).split())
    build = re.search(rf"Vesperwake {version_name} · code (\d+) standard · ([0-9a-f]{{7,40}})\b", text)
    need(build and build[1] == str(version) and source.startswith(build[2]),
         "Diagnostics did not identify the exact signed build")
    mode, setting = ("Essential motion", "off") if reduced else ("Full motion", "on")
    need(mode+" · " in text and "Android animators "+setting+" · weather " in text,
         "Diagnostic motion policy disagrees with the guest setting")
    match = re.search(r"Last ground movement · (.+?) (\d+) pose changes in (\d+) moving submissions "
                      r"(\d+) missing body draws · (\d+) Vulkan presents Surface (\d+) / (\d+) · tick (\d+)", text)
    need(match and match[1] != "none", "No observed ground movement")
    changes, moving, missing, presents, epoch, generation, tick = map(int, match.groups()[1:])
    # A frozen travelling pose fails. Never prescribe a frame rate or
    # minimum quantity of frames for the software-rendered emulator.
    need(0 < changes < moving and presents > 0, "No changing Hero pose during travel")
    scenery = re.search(r"(Low|Medium|High|Intense|Custom) · (Efficiency|Balanced|Performance|Overdrive) "
                        r"Vista (\d+) · stars (\d+) · rain (\d+) Wet lamp accents (on|off)", text)
    need("Direct Vulkan confirmed" in text and scenery, "Missing Vulkan / scenery report")
    return dict(mode=mode, ground=match[1], changes=changes, moving=moving, missing=missing,
                presents=presents, epoch=epoch, generation=generation, tick=tick,
                scenery=scenery[1], profile=scenery[2], vista=int(scenery[3]),
                stars=int(scenery[4]), rain=int(scenery[5]), accents=scenery[6])


def diagnostics(folder, tag, version, source, adb, wait, tap, tap_setting, nodes, settle):
    tap("Pause")
    tap_setting("Game diagnostics")
    wait("Game diagnostics")
    pages, lines = [], []
    headings = {"Installed build", "Last Hero motion", "Display", "Scenery", "Reading the figures"}
    deadline = time.monotonic()+55
    while time.monotonic() < deadline and len(pages) < 8:
        try:
            tree = list(nodes())
        except (RuntimeError, ET.ParseError, subprocess.TimeoutExpired):
            time.sleep(.35)
            continue
        if not tree:
            time.sleep(.35)
            continue
        labels = [" ".join(n.get("text", "").split()) for n in tree if n.get("text")]
        for label in labels:
            if label not in lines:
                lines.append(label)
        file = f"{tag}-report-{len(pages)}.png"
        image = save_capture(folder/file, adb("exec-out", "screencap", "-p", binary=True))
        pages.append(dict(file=file, labels=labels, **image))
        # Seek all the way to the bottom. A clipped text row can appear
        # in the hierarchy before all of its ink is on the screen.
        copy = next((n for n in tree if n.get("text") == "Copy report"), None)
        if copy is not None and xy(copy)[3]-xy(copy)[1] >= 36:
            break
        pane = next((n for n in tree if n.get("class") == "android.widget.ScrollView"
                     and n.get("scrollable") == "true"), None)
        need(pane is not None, "Missing diagnostics scroll container")
        l, t, r, b = xy(pane)
        x = (l+r)//2
        adb("shell", "input", "swipe", x, b-(b-t)//5, x, t+(b-t)//3, 400)
        time.sleep(.35)
    need(headings.issubset(lines) and "Copy report" in lines and
         any(s.startswith("Move along level ground") for s in lines),
         "Incomplete report: "+str(headings.difference(lines)))
    counts = parse_diagnostics(lines, version, source, tag == "reduced")
    tap("Back to pause")
    wait("Expedition paused")
    tap("Resume expedition")
    settle()
    wait("Equipment · Mica")
    return dict(pages=pages, counters=counts)


def exercise_motion(args, report, adb, wait, tap, tap_setting, stock, position, nodes,
                    close, open_title, select_hero, settle, resume, presentation, mine):
    need(args.previous and report["candidate"] and report["package"] == PKG,
         "Motion requires the verified upgraded production package")
    folder = args.out / "motion"
    folder.mkdir()
    result = {k: report[k] for k in ("candidate", "source", "run", "package", "abi", "physical_device")}
    version = next(int(s["stage"][1:].split("-")[0])
                   for s in report["snapshots"] if s["stage"].endswith("-upgraded"))
    result.update(hero="Mica", world=3, seed=142, version=version, displays=[])
    def save():
        (folder/"motion.json").write_text(json.dumps(result, indent=2)+"\n", encoding="utf-8")
    with motion_guest(adb, args.serial):
        close()
        open_title()
        select_hero("Mica")
        tap("New expedition")
        wait("Start World 3")
        wait("Continental · Nightfall")
        tap_setting("World name, optional")
        adb("shell", "input", "text", "Footfall")
        wait("Footfall")
        tap_setting("World seed, signed 64-bit integer")
        adb("shell", "input", "text", "142")
        wait("142")
        tap("Create World")
        wait("World 3 is ready", seconds=90)
        tap("Enter expedition")
        settle()
        wait("Equipment · Mica")
        close()
        for tag, size in (("reduced", "540x1200"), ("compact", "540x1200"), ("unfolded", "988x1024")):
            if tag == "compact":
                adb("shell", "settings", "put", "global", "animator_duration_scale", 1)
            adb("shell", "wm", "size", size)
            adb("shell", "wm", "density", 216)
            time.sleep(2)
            before, items = resume()
            wait("Equipment · Mica")
            field = xy(wait("Vesperwake world", prefix=True))
            controls = {key: xy(wait(key)) for key in ("Jump", "Use", "Target lock")}
            scales = {key: adb("shell", "settings", "get", "global", key).strip() for key in
                      ("animator_duration_scale", "window_animation_scale", "transition_animation_scale")}
            need(float(scales["animator_duration_scale"]) == (0 if tag == "reduced" else 1)
                 and override(adb, "size") == size and
                 override(adb, "density") == "216", "Display settings not applied")
            row = dict(tag=tag, size=size, density=216, settings=scales, field=field, controls=controls,
                       atlas=presentation(), start=before, inventory=items, bursts=[])
            result["displays"].append(row)
            def take(name, gesture):
                row["bursts"].append(burst(adb, folder, f"{tag}-{name}", gesture))
                save()
            def footing(index, direction):
                try:
                    return position(index)
                except RuntimeError as exc:
                    # Marks deduplicate an exact return to spawn and reject
                    # ledge edges. Keep the original index and record the step.
                    if str(exc) != f"Fresh world never reported trailmark {index}":
                        raise
                    _, x, y, end, _, _ = next(swipes(field, 216))[1]
                    take(f"step-{index}", ("swipe", x, y, x+direction*(end-x)*2, y, 800))
                    return position(index)
            for label, gesture in swipes(field, 216):
                take(label, gesture)
                if label == "run":
                    row["diagnostics"] = diagnostics(folder, tag, version, result["source"],
                                                     adb, wait, tap, tap_setting, nodes, settle)
                    save()
                    row["east"] = footing(2, 1)
                    need(row["east"][0] > before[0], "No eastward travel on updated APK")
            row["west"] = footing(3, -1)
            need(row["west"][0] < row["east"][0], "No westward return on updated APK")
            take("jump", ("tap", *centre(controls["Jump"])))
            need(stock() == items, "Travel changed the hotbar")
            if tag == "unfolded":
                key = centre(controls["Target lock"])
                for armed in (True, False):
                    adb("shell", "input", "touchscreen", "swipe", *key, *key, 950)
                    settle()
                    need(wait("Target lock").get("selected") == str(armed).lower(), "Wrong stance")
                    if armed:
                        x, y = centre(controls["Use"])
                        take("strike", ("swipe", x, y, x-100, y, 1100))
                need(stock() == items, "Weapon exercise changed material counts")
                count = 0
                def mining(*command, **kwargs):
                    nonlocal count
                    need(command[:3] == ("shell", "input", "touchscreen"), "Unexpected mine input")
                    count += 1
                    take(f"mine-{count}", command[3:])
                mine(mining)
                earned = stock()
                material = next(k for k in earned if earned[k] > items[k])
                for name, label in (("build", material+", "), ("pick", "Mossbound pick,")):
                    tap(label, prefix=True)
                    need(wait(label, prefix=True).get("selected") == "true", "Unconfirmed tool change")
                    row[name] = save_capture(folder/f"{tag}-{name}.png",
                                             adb("exec-out", "screencap", "-p", binary=True))
                need(stock() == earned, "Selecting tools changed material counts")
                row["mined"] = earned
            save()
            close()
    result["complete"] = True
    save()
    stage("SIGNED_MOTION_CAPTURE_PASS world=3 screens=2 animators=0,1 hero=Mica")
