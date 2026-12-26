#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Cook owner-supplied Chimera Foundry layers for the occupied habitat signs.

python tools/compile_habitat.py CACHE_DIR --fetch [--check]
Python 3.11+, Pillow 13. Authenticated GitHub CLI for the first fetch only.
Pin f121c23d5b78e79fe20a827bfba645af90c636db, Atelier batch 03 and Eye Reeds.
Code license applies to the compiler. Source art retains the owner's terms.
"""
import argparse
import base64
import hashlib
import io
import json
from pathlib import Path
import subprocess
import zipfile

from PIL import Image

TARGET = Path(__file__).resolve().parents[1] / "app/src/main/cpp/habitat_cells.inc"
PACKS = [
    ("CF-Riverbank-Microfauna-v1.0.0.zip", "60ccfeb4e7c45ada51dd4de9534aaa08c6c1379e",
     "3748c5d62d9d4795d7269f710654e596d49aa684fa5f8b765e3934887c3f07b9"),
    ("CF-Living-World-Eye-Reeds-1.0.0.zip", "2bd312c14e0eebe1460feac5e1474fe5a05d8c40",
     "7aefd31271728293243dd72a076e263e83e10d6793cf447d7f714675b4fbac1d"),
    ("CF-Riparian-Living-World-v1.0.0.zip", "c1087b3d366801a6e9d03b84ff43aaacff34248a",
     "718535b1e25a0ede09b85af7bc0118596a4974d9ba1640b7ba06c96b07736db0"),
]
# First two signs are the calm and startled state of the same shoal.
CLIPS = {
    "glassminnows-turn": ("shoal", .27),
    "glassminnows-scatter": ("scatter", .27),
    "lumen-jellies-contract": ("jellies", .47),
    "brass-pollen-bee": ("bee", .68),
    "citrine-veil-sipping": ("veil", .54),
    "sable-ants-detour": ("ants", .29),
    "glassneedle-hover": ("needle", .68),
    "mycelial-breath": ("fungus", .29),
    "basalt-pool-bubbles": ("embers", .26),
}
W, H = 1280, 32


def require(cond, message):
    if not cond:
        raise ValueError(message)


def source(directory, pack, fetch):
    name, blob, digest = pack
    path = directory / name
    if not path.exists() and fetch:
        response = subprocess.check_output(
            ["gh", "api", "repos/ShamelesAbyss/Chimera-Foundry/git/blobs/" + blob])
        raw = base64.b64decode(json.loads(response)["content"])
        require(hashlib.sha256(raw).hexdigest() == digest, "Unverified Foundry pack")
        directory.mkdir(parents=True, exist_ok=True)
        path.write_bytes(raw)
    raw = path.read_bytes()
    require(hashlib.sha256(raw).hexdigest() == digest, "Foundry pack drift")
    return zipfile.ZipFile(io.BytesIO(raw))


def extract(archive, clip, scale):
    root = next(p.rsplit("/", 1)[0] for p in archive.namelist() if p.endswith("/manifest.json"))
    sheet = Image.open(io.BytesIO(archive.read(root + "/" + clip["atlas"]))).convert("RGBA")
    w, h = clip["cell_px"]
    require(list(sheet.size) == clip["atlas_px"], "Atlas changed")
    px, py = clip["pivot_px"]
    end = 0
    for entry in clip["frames"]:
        x, y, width, height = entry["rect_px"]
        dx, dy = entry["trim_xy"]
        require(x >= 0 and y >= 0 and width > 0 and height > 0 and
                x+width <= sheet.width and y+height <= sheet.height and
                dx >= 0 and dy >= 0 and dx+width <= w and dy+height <= h, "Trim outside sheet")
        source_cell = Image.new("RGBA", (w, h))
        source_cell.paste(sheet.crop((x, y, x+width, y+height)), (dx, dy))
        small = source_cell.resize((round(w*scale), round(h*scale)), Image.Resampling.LANCZOS)
        # Threshold after premultiplied filtering to keep fine antennae,
        # clustered fins and floating motes. Fully transparent gutters.
        cell = Image.new("RGBA", small.size)
        for j in range(small.height):
            for i in range(small.width):
                r, g, b, a = small.getpixel((i, j))
                if a >= 48:
                    rgb = tuple(min(255, round((v/255)**.78*291)) for v in (r, g, b))
                    cell.putpixel((i, j), (*rgb, 255))
        bounds = cell.getbbox()
        require(bounds is not None, clip["id"] + " empty frame")
        ms = entry["duration_ms"]
        require(0 < ms <= 1000, "Frame timing")
        end += ms
        yield cell.crop(bounds), bounds[0]-round(px*small.width/w), bounds[1]-round(py*small.height/h), end


def compile_page(directory, fetch):
    clips = {}
    for pack in PACKS:
        with source(directory, pack, fetch) as archive:
            metadata = json.loads(archive.read(next(p for p in archive.namelist() if p.endswith("/manifest.json"))))
            for clip in metadata["clips"]:
                name = clip["id"]
                if name not in CLIPS:
                    continue
                frames = list(extract(archive, clip, CLIPS[name][1]))
                require(1 < len(frames) <= 12 and len({f[0].tobytes() for f in frames}) > 1, name)
                clips[name] = frames
    tracks = []
    poses = []
    for name, (symbol, _) in CLIPS.items():
        tracks.append((symbol, len(poses), len(clips[name])))
        poses.extend(clips[name])
    atlas = Image.new("RGBA", (W, H))
    skyline = [0]*W
    records = [None]*len(poses)
    for i in sorted(range(len(poses)), key=lambda i: -poses[i][0].height):
        cell, dx, dy, end = poses[i]
        w, h = cell.size
        # Each crop owns a transparent pixel of padding on every edge.
        y, x = min((max(skyline[l:l+w+2]), l) for l in range(W-w-1))
        require(y+h+2 <= H, "Habitat shelf overflow")
        skyline[x:x+w+2] = [y+h+2]*(w+2)
        atlas.paste(cell, (x+1, y+1))
        records[i] = (x+1, y+1, w, h, dx, dy, end)
    data = []
    for i, (r, g, b, a) in enumerate(atlas.get_flattened_data()):
        if a:
            data.append((i << 16) | ((r >> 3) << 11) | ((g >> 2) << 5) | (b >> 3))
    require(len(data) <= 16000, "Compressed habitat budget")
    code = "// Generated by tools/compile_habitat.py from the pinned Chimera Foundry layers.\n"
    code += "constexpr Pose frames[]={\n"
    code += "".join("    {" + ",".join(map(str, row)) + "},\n" for row in records)
    code += "};\n"
    code += "".join(f"constexpr Clip {key}={{{first},{count}}};\n" for key, first, count in tracks)
    code += "constexpr uint32_t dots[]={\n"
    code += "".join("    " + ",".join(f"0x{v:08x}" for v in data[i:i+8]) + ",\n"
                    for i in range(0, len(data), 8))
    code += "};\n"
    print(f"{len(tracks)} clips, {len(poses)} frames, {len(data)} opaque texels, {sum(skyline)} reserved")
    return code, atlas


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("cache", type=Path)
    parser.add_argument("--fetch", action="store_true")
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    compiled, _ = compile_page(args.cache, args.fetch)
    if args.check:
        require(compiled == TARGET.read_text(encoding="utf8"), "Habitat layer needs rebuilding")
    else:
        TARGET.write_text(compiled, encoding="utf8", newline="\n")
    print(TARGET.name, hashlib.sha256(compiled.encode()).hexdigest())
