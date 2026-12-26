#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Build the five in-game equipment clips from the owner's pinned Arsenal pack.

python tools/compile_arsenal.py CACHE_DIR --fetch [--check]
Python 3.11+, Pillow 13, authenticated GitHub CLI only for initial download.
Source: ShamelesAbyss/Chimera-Foundry, atelier/batches/03-habitat/packs.
Atelier's handoff describes original work with no third-party stock. The
owner supplied these assets for Vesperwake. The code license above applies
to this compiler. Source art retains the owner's terms.

Mounted by existing pattern ID: reed spear, buckler, wire sword, hook
halberd, bell staff. The Tidebough manifest's bow sheet is missing, and
the tome has no corresponding pattern. Both remain outside this shelf.
No scene previews, example actors, inferred projectile physics or alternate bindings.
"""
import argparse
import base64
import hashlib
import io
import json
from pathlib import Path
import subprocess
import zipfile

from PIL import Image, ImageFilter

ROOT = Path(__file__).resolve().parents[1]
KOTLIN = ROOT / "app/src/main/java/com/shamelessabyss/vesperwake"
PIN = "f121c23d5b78e79fe20a827bfba645af90c636db"
PACK = "CF-Arsenal-Seven-Families-and-Material-Reactions-0.1.0.zip"
BLOB = "f7e16b9dd05953c1fa1490bf3ed30e72801cff4b"
DIGEST = "af26196ad6b2d2e9bd5c969bb99a736c26a557f428ccca286331168ce29938fe"
# Kit ID, clip, world pixels per source pixel, grip relative to the hero, release pose.
MOUNTS = [
    (1, "reedglass", .54, 14, -3, 8),
    (6, "brass", .27, -11, 2, 7),
    (13, "nethraz", .38, 14, -1, 6),
    (15, "cinderbark", .50, 14, -2, 11),
    (28, "siltwake", .44, 14, -3, 11),
]
CELL = 80
COLS = 16
WIDTH = 1280
HEIGHT = 480  # the next 32 rows belong to the habitat layers
OFFSET = 512


def require(ok, message):
    if not ok:
        raise ValueError(message)


def source(directory, fetch):
    path = directory / PACK
    if fetch and not path.exists():
        response = subprocess.check_output([
            "gh", "api", "repos/ShamelesAbyss/Chimera-Foundry/git/blobs/" + BLOB])
        raw = base64.b64decode(json.loads(response)["content"])
        require(hashlib.sha256(raw).hexdigest() == DIGEST, "Unverified Arsenal pack")
        directory.mkdir(parents=True, exist_ok=True)
        path.write_bytes(raw)
    raw = path.read_bytes()
    require(hashlib.sha256(raw).hexdigest() == DIGEST, "Arsenal pack drift")
    return zipfile.ZipFile(io.BytesIO(raw))


def frames(archive, name):
    if name in ("brass", "nethraz"):
        prefix = "nethraz-alpha-locked/"
        meta = json.loads(archive.read(prefix + "arsenal.json"))
        clip = meta["clips"]["block" if name == "brass" else "narrow"]
        paths = [prefix + clip["shield_only" if name == "brass" else "equipment"]]
    else:
        meta = clip = json.loads(archive.read(name + ".json"))
        paths = [clip["layers"]["equipment"]]
        if name == "siltwake":
            paths.append(clip["layers"]["charge"])
    require(meta["facing"] == "east" and meta["origin"] == "top-left" and
            meta["units"] == "pixels", name + " coordinate system")
    sheets = [Image.open(io.BytesIO(archive.read(p))).convert("RGBA") for p in paths]
    ms = clip["frame_ms"]
    require(1 < len(ms) <= 24 and all(0 < value <= 150 for value in ms) and
            abs(sum(ms) - clip["duration_ms"]) <= 1, name + " timing")
    for rect, anchors, duration in zip(clip["rectangles"], clip["anchors"], ms, strict=True):
        x, y, w, h = rect
        cell = Image.new("RGBA", (w, h))
        for sheet in sheets:
            require(x >= 0 and y >= 0 and w > 0 and h > 0 and
                    x+w <= sheet.width and y+h <= sheet.height, name + " crop")
            cell.alpha_composite(sheet.crop((x, y, x+w, y+h)))
        px, py = anchors["shield_pivot" if name == "brass" else "grip"]
        require(0 <= px < w and 0 <= py < h and cell.getbbox(), name + " anchor")
        yield cell, px, py, duration


def sprite(image, px, py, scale, tilt):
    # Place the grip on a common origin before reducing. Favor lit opaque
    # details over dark transparent edge pixels at the field's pixel scale.
    work = Image.new("RGBA", (256, 256))
    work.alpha_composite(image, (128 - round(px), 128 - round(py)))
    if tilt:
        work = work.rotate(tilt, resample=Image.Resampling.BICUBIC)
    n = round(scale*256/2)*2
    thumb = work.resize((n, n), Image.Resampling.LANCZOS)
    alpha = work.getchannel("A").filter(ImageFilter.MaxFilter(3))
    alpha = alpha.resize((n, n), Image.Resampling.BOX)
    scaled = Image.new("RGBA", (CELL, CELL))
    for j in range(n):
        for i in range(n):
            r, g, b, a = thumb.getpixel((i, j))
            if a < 24 or alpha.getpixel((i, j)) < 72:
                continue
            x, y = i + (CELL-n)//2, j + (CELL-n)//2
            require(0 < x < CELL-1 and 0 < y < CELL-1, "Equipment exceeds cell")
            def brighten(v):
                return min(255, round((v / 255)**.72 * 315))
            scaled.putpixel((x, y), (brighten(r), brighten(g), brighten(b), 255))
    require(scaled.getbbox(), "Empty pose")
    return scaled


def generate(archive):
    atlas = Image.new("RGBA", (WIDTH, HEIGHT))
    records = []
    ready = {}
    badges = {}
    for row, (idx, name, scale, grip_x, grip_y, contact) in enumerate(MOUNTS):
        clips = list(frames(archive, name))
        start = len(records)
        poses = []
        for i, (image, px, py, ms) in enumerate(clips):
            # Sheath the sword upright at rest, then turn it through the
            # original open-eye sequence at the hand as the hit resolves.
            tilt = max(0, 1 - min(i, len(clips)-1-i)/5)*52 if name == "nethraz" else 0
            pose = sprite(image, px, py, scale, tilt)
            poses.append(pose)
            x = (len(records) % COLS)*CELL
            y = (len(records) // COLS)*CELL
            require(y+CELL <= HEIGHT and x+CELL <= WIDTH, "Resident shelf overflow")
            atlas.paste(pose, (x,y))
            l, t, r, b = pose.getbbox()
            records.append((OFFSET+x+l, y+t, r-l, b-t, grip_x+l-40, grip_y+t-40, ms))
        require(len(set(p.tobytes() for p in poses)) >= 2, name + " static track")
        snap = records[start]
        require(-26 <= snap[4] and snap[4]+snap[2] <= 38 and -41 <= snap[5] and
                snap[5]+snap[3] <= 25, f"{name} portrait overflow {snap}")
        ready[idx] = (start, len(poses), contact)
        badges[idx] = poses[0].crop(poses[0].getbbox())
    return atlas, records, ready, badges


def rgb12(color):
    return sum(round(value / 17) << shift for value, shift in zip(color, (8, 4, 0)))


def source_files(archive):
    atlas, records, ready, badges = generate(archive)
    def words(image):
        return [(i << 12) | rgb12(pixel) for i, pixel in enumerate(image.get_flattened_data()) if pixel[3]]

    cells = words(atlas)
    require(len(cells) <= 24000, "Embedded art budget")
    note = "// Generated by tools/compile_arsenal.py from Chimera Foundry " + PIN + "\n"
    def lines(values, count, indent="    "):
        return "".join(indent + ",".join(values[i:i+count]) + ",\n"
                       for i in range(0, len(values), count))
    native = note + "// A row-major texel index in the upper right shelf, followed by RGB444.\n"
    native += "constexpr uint32_t ink[]={\n" + lines([f"0x{w:08x}" for w in cells], 8) + "};\n"

    kotlin = note + "package com.shamelessabyss.vesperwake\n\n"
    kotlin += "internal object ArsenalFrames {\n"
    kotlin += "    // Atlas origin, cropped size, offset from hero, duration in milliseconds.\n"
    kotlin += "    val poses=intArrayOf(\n"
    kotlin += "".join("        " + ",".join(map(str, r)) + ",\n" for r in records)
    kotlin += "    )\n"
    for item, (first, count, contact) in ready.items():
        kotlin += f"    val pose{item}=ArsenalClip({first},{count},{contact},intArrayOf(\n"
        kotlin += lines([str(w) for w in words(badges[item])], 12, "        ")
        kotlin += "    ))\n"
    kotlin += "    fun forItem(id:Int):ArsenalClip?=when(id){\n"
    kotlin += "".join(f"        {item}->pose{item}\n" for item in ready)
    kotlin += "        else->null\n    }\n}\n"
    return {ROOT / "app/src/main/cpp/arsenal_cells.inc": native, KOTLIN / "ArsenalFrames.kt": kotlin}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("cache", type=Path)
    parser.add_argument("--fetch", action="store_true")
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    with source(args.cache, args.fetch) as archive:
        for path, text in source_files(archive).items():
            if args.check:
                require(text == path.read_text(encoding="utf8"), f"{path.name} needs rebuilding")
            else:
                path.write_text(text, newline="\n", encoding="utf8")
            print(path.name, hashlib.sha256(text.encode()).hexdigest())
