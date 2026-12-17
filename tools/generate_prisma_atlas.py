#!/usr/bin/env python3
"""Original Vesperwake PRISMA artwork. No downloaded/reference game assets.

Reproduce with Python 3 + Pillow: python3 tools/generate_prisma_atlas.py
Verify checked-in pixels/padding: python3 tools/generate_prisma_atlas.py --check
All randomness is local and seeded; no timestamps enter the PNGs.
"""
from __future__ import annotations

import argparse
import hashlib
import random
from pathlib import Path

from PIL import Image, ImageDraw, PngImagePlugin

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "app/src/main/assets/prisma"
TILE = 24
PAD = 2
VARIANTS = 3
MASKS = 16  # connected N=1, E=2, S=4, W=8
TERRAIN_COLS = 16
ACTOR_COLS = 9
POSES = (("idle", 4), ("walk", 8), ("air", 2), ("mine", 4), ("rise", 2), ("fall", 2), ("land", 2))
PALETTES = {
    1: ("#383644", "#514855", "#6b5a68", "#94728b", "#adc9a2", "#567b73"),
    2: ("#342733", "#53404e", "#735368", "#966b80", "#c29b9a", "#5b6473"),
    3: ("#282b40", "#3e4057", "#595a75", "#7a809c", "#a2b5bd", "#536e83"),
    4: ("#362443", "#513650", "#795074", "#a879af", "#ead4f3", "#5cb4b0"),
    5: ("#1c1e2c", "#2e3041", "#454255", "#635970", "#8b8494", "#52576b"),
}


def tile_art(material: int, mask: int, variant: int) -> Image.Image:
    """Hand-designed pixel motifs with seeded mineral flecks, never smooth noise."""
    rng = random.Random(0x51A7 + material * 1103 + variant * 101)
    p = PALETTES[material]
    im = Image.new("RGBA", (TILE, TILE), p[1])
    d = ImageDraw.Draw(im)
    # Interlocking broad strata rather than an undifferentiated random checkerboard.
    for y in range(2, TILE, 5):
        bend = rng.randrange(-2, 3)
        d.line([(0, y), (8, y + bend), (17, y + 1), (23, y - 1)], fill=p[0])
        d.line([(1, y + 1), (9, y + bend + 1), (17, y + 2)], fill=p[2])
    for _ in range(24):
        x, y = rng.randrange(2, 22), rng.randrange(2, 22)
        shade = p[2] if rng.randrange(3) else p[3]
        d.rectangle((x, y, min(23, x + rng.randrange(1, 4)), y), fill=shade)
        if rng.randrange(4) == 0:
            d.point((x, min(23, y + 1)), fill=p[0])
    if material in (1, 2):
        # Tangled earth roots and embedded pale salt chips.
        for x in (5 + variant, 15 - variant):
            d.line([(x, 5), (x + 2, 10), (x - 1, 15), (x + 2, 20)], fill=p[0])
            d.line([(x + 1, 10), (x + 4, 12)], fill=p[2])
        d.rectangle((17, 15, 19, 16), fill=p[4])
        d.point((16, 16), fill=p[3])
    elif material == 3:
        # Angular slate plates, oxidised seams and glinting mica.
        d.line([(2, 17), (7, 14), (13, 16), (19, 11), (23, 12)], fill=p[0])
        d.line([(3, 18), (8, 15), (13, 17), (19, 12)], fill=p[5])
        d.rectangle((6 + variant * 3, 6, 8 + variant * 3, 7), fill=p[4])
        d.point((8 + variant * 3, 8), fill=p[3])
    elif material == 4:
        # Saltglass crystal cluster: opaque facets, not an additive ore detector.
        for x, y, size in ((7, 8, 5), (15, 15, 6), (20, 5, 3)):
            x += variant - 1
            d.polygon([(x, y - size), (x + 3, y), (x, y + size), (x - 3, y)], fill=p[0])
            d.polygon([(x, y - size + 1), (x + 2, y), (x, y + size - 1)], fill=p[3])
            d.polygon([(x, y - size + 1), (x, y + size - 1), (x - 2, y)], fill=p[5])
            d.line([(x, y - size + 1), (x, y + 1)], fill=p[4])
            d.point((x + 1, y), fill="#ffffff")
    else:
        # Dense bedrock basalt columns and muted inclusions.
        for x in (4, 12, 20):
            d.line([(x, 0), (x - 2, 9), (x + 1, 17), (x, 23)], fill=p[0])
            d.line([(x + 1, 1), (x - 1, 9), (x + 2, 16)], fill=p[2])
        d.rectangle((9, 18, 11, 19), fill=p[5])
    # Only disconnected borders get a bevel. Connected borders retain full strata.
    if not mask & 1:
        d.rectangle((0, 0, 23, 1), fill=p[4] if material != 5 else p[3])
        d.line((0, 2, 23, 2), fill=p[3])
    if not mask & 2:
        d.rectangle((22, 0, 23, 23), fill=p[0])
        d.line((21, 2, 21, 21), fill=p[2])
    if not mask & 4:
        d.rectangle((0, 22, 23, 23), fill=p[0])
        d.line((2, 21, 21, 21), fill=p[2])
    if not mask & 8:
        d.line((0, 0, 0, 23), fill=p[3])
        d.line((1, 1, 1, 21), fill=p[2])
    if material == 1 and not mask & 1:
        # Five-pixel moss crown, drooping tufts within the tile's collision bounds.
        d.rectangle((0, 0, 23, 2), fill="#9bcba8")
        d.line((0, 3, 23, 3), fill="#547e73")
        for x in range(2, 24, 5):
            depth = 4 + (x + variant) % 3
            d.rectangle((x, 2, x + 1, depth), fill="#729f87")
            d.point((x, 0), fill="#dfecd0")
    return im


def surveyor_art(pose: str, frame: int) -> Image.Image:
    """32x48 Saltglass Surveyor facing right; anchor (16,24), feet near y=46."""
    im = Image.new("RGBA", (32, 48))
    d = ImageDraw.Draw(im)
    ink, shade, coat = "#211e32", "#574161", "#96769b"
    salt, brass, teal = "#e7dccf", "#cc9b6c", "#79bcb8"
    bob = (0, -1, 0, 0)[frame % 4] if pose == "walk" else 0
    stride = (0, 1, 3, 2, 0, -1, -3, -2)[frame % 8] if pose == "walk" else 0
    if pose == "air":
        stride = 3 if frame == 0 else 2
        bob = -1
    if pose == "rise":
        stride, bob = (2, -2) if frame == 0 else (3, -1)
    elif pose == "fall":
        stride, bob = (1, 0) if frame == 0 else (2, 1)
    elif pose == "land":
        stride, bob = (2, 3) if frame == 0 else (1, 1)
    # Legs and two sole highlights; no frame changes the actor's physics bounds.
    d.rectangle((11 - stride, 34, 15 - stride, 43), fill=ink)
    d.rectangle((19 + stride, 34, 23 + stride, 43), fill=ink)
    d.rectangle((10 - stride, 43, 16 - stride, 45), fill="#40354b")
    d.rectangle((19 + stride, 43, 26 + stride, 45), fill="#40354b")
    d.line((11 - stride, 44, 16 - stride, 44), fill=brass)
    d.line((20 + stride, 44, 25 + stride, 44), fill=brass)
    if pose in ("rise", "fall", "land"):
        # Original tailored flight silhouette: tucked knees on ascent, extended
        # soles on descent, compressed coat and bent knees on contact/recovery.
        # Keep the helmet, visor, sample pack and lantern identity unchanged.
        d.rectangle((5, 39, 29, 47), fill=(0, 0, 0, 0))
        if pose == "rise":
            knees = ((10, 35, 14, 39), (21, 34, 25, 39))
            soles = ((8, 39, 14, 41), (22, 38, 28, 40))
        elif pose == "fall":
            knees = ((12, 36, 16, 43), (20, 36, 24, 44))
            soles = ((11, 43, 17, 45), (20, 44, 27, 46))
        else:
            knees = ((9, 38, 14, 42), (22, 38, 26, 43)) if frame == 0 else ((11, 37, 15, 43), (20, 37, 24, 43))
            soles = ((8, 43, 15, 45), (22, 43, 29, 45)) if frame == 0 else ((10, 43, 16, 45), (20, 43, 27, 45))
        for knee in knees:
            d.rectangle(knee, fill=ink)
        for sole in soles:
            d.rectangle(sole, fill="#40354b")
            d.line((sole[0]+1, sole[3]-1, sole[2]-1, sole[3]-1), fill=brass)
    # Backpack: metal fittings, rolled field map and bottled sea-green sample.
    d.rectangle((7, 19 + bob, 12, 31 + bob), fill=ink)
    d.rectangle((8, 20 + bob, 11, 29 + bob), fill="#66546b")
    d.rectangle((6, 20 + bob, 8, 25 + bob), fill=salt)
    d.line((6, 21 + bob, 8, 21 + bob), fill=brass)
    # Long split coat silhouette, pixel stair-stepped shoulder contour.
    tail = 1 if pose == "walk" and frame % 4 < 2 else 0
    d.polygon([(12, 18 + bob), (21, 18 + bob), (24, 23 + bob),
               (26 + tail, 38), (21, 37), (18, 33), (15, 39),
               (9 - tail, 38), (11, 26 + bob)], fill=ink)
    d.polygon([(13, 19 + bob), (20, 19 + bob), (23, 25 + bob),
               (25, 36), (20, 34), (17, 30), (14, 37), (11, 36)], fill=coat)
    d.polygon([(13, 22 + bob), (16, 24 + bob), (15, 34), (12, 36)], fill=shade)
    d.line([(21, 23 + bob), (22, 29 + bob), (24, 34)], fill="#b596b3")
    d.line([(13, 20 + bob), (16, 24 + bob), (20, 20 + bob)], fill=teal)
    d.rectangle((13, 28 + bob, 23, 29 + bob), fill="#443846")
    d.rectangle((18, 28 + bob, 20, 30 + bob), fill=brass)
    d.rectangle((20, 23 + bob, 22, 25 + bob), fill=salt)
    d.point((21, 24 + bob), fill=teal)
    # Saltglass hood/helmet: ivory rim with an amber horizontal visor.
    d.rectangle((11, 6 + bob, 24, 16 + bob), fill=ink)
    d.rectangle((13, 4 + bob, 22, 17 + bob), fill=ink)
    d.rectangle((12, 7 + bob, 23, 15 + bob), fill=salt)
    d.rectangle((14, 5 + bob, 21, 7 + bob), fill="#b7b1b3")
    d.rectangle((15, 8 + bob, 25, 13 + bob), fill="#3a354d")
    d.line((17, 10 + bob, 24, 10 + bob), fill="#ffdb99")
    d.line((19, 11 + bob, 24, 11 + bob), fill="#bc8d68")
    d.point((23, 9 + bob), fill="#fff4ce")
    d.line((12, 15 + bob, 16, 17 + bob), fill=brass)
    d.rectangle((17, 17 + bob, 20, 18 + bob), fill=shade)
    # Lantern arm; idle lantern sways without needing a realtime clock.
    sway = (0, 1, 0, -1)[frame % 4] if pose == "idle" else (frame % 3) - 1
    d.line([(12, 22 + bob), (8, 26 + bob), (5 + sway, 28 + bob)], fill=ink, width=3)
    d.line([(12, 22 + bob), (8, 25 + bob), (5 + sway, 27 + bob)], fill=brass)
    lx, ly = 3 + sway, 29 + bob
    d.rectangle((lx, ly, lx + 5, ly + 8), fill=ink)
    d.line((lx + 1, ly - 2, lx + 4, ly - 2), fill=brass)
    d.rectangle((lx + 1, ly + 1, lx + 4, ly + 6), fill="#f1be79")
    d.rectangle((lx + 2, ly + 2, lx + 3, ly + 5), fill="#fff1b2")
    d.line((lx, ly + 7, lx + 5, ly + 7), fill=brass)
    if pose == "mine":
        # Pick sweeps in-front; surveyor silhouettes remain complete inside frame.
        tip = ((29, 20), (30, 24), (29, 28), (27, 25))[frame % 4]
        d.line([(22, 25 + bob), (26, 25), tip], fill=ink, width=3)
        d.line([(22, 24 + bob), (26, 24), tip], fill=brass)
        d.line((tip[0] - 2, tip[1] - 2, min(31, tip[0] + 1), tip[1] + 2), fill=salt)
    return im


def pack(sprites: list[Image.Image], cols: int) -> Image.Image:
    w, h = sprites[0].size
    stride_x, stride_y = w + PAD * 2, h + PAD * 2
    rows = (len(sprites) + cols - 1) // cols
    atlas = Image.new("RGBA", (cols * stride_x, rows * stride_y))
    for i, sprite in enumerate(sprites):
        ox, oy = (i % cols) * stride_x + PAD, (i // cols) * stride_y + PAD
        atlas.paste(sprite, (ox, oy))
        # Copy each edge/corner pixel outwards, including alpha; no scaling filter.
        for dy in range(-PAD, h + PAD):
            for dx in range(-PAD, w + PAD):
                if 0 <= dx < w and 0 <= dy < h:
                    continue
                atlas.putpixel((ox + dx, oy + dy), sprite.getpixel((min(w - 1, max(0, dx)), min(h - 1, max(0, dy)))))
    return atlas


def generated() -> dict[str, Image.Image]:
    terrain = [tile_art(m, mask, v) for m in range(1, 6) for mask in range(MASKS) for v in range(VARIANTS)]
    actor = [surveyor_art(pose, f) for pose, count in POSES for f in range(count)]
    return {"terrain_atlas.png": pack(terrain, TERRAIN_COLS), "surveyor_atlas.png": pack(actor, ACTOR_COLS)}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="fail if committed atlas pixels differ")
    args = parser.parse_args()
    assets = generated()
    if args.check:
        for name, expected in assets.items():
            with Image.open(OUT / name) as actual:
                assert actual.mode == "RGBA" and actual.size == expected.size, name
                assert actual.tobytes() == expected.tobytes(), f"{name}: regenerate assets"
        # Pin the complete old two rows, including extrusion, to published #71.
        legacy = assets["surveyor_atlas.png"].crop((0, 0, 324, 104))
        assert hashlib.sha256(legacy.tobytes()).hexdigest() == "a878c17f8a8ef76e9c5a61d11b8e1652f8d36e8f6fd6c8fb1ac02931ad8b37e5"
        assert hashlib.sha256((OUT / "terrain_atlas.png").read_bytes()).hexdigest() == "38d4c4a7b30cdcfa10b338a70564f36a6d6afe8e83eb7ce2e926d9eee86804f3"
        for pose in ("rise", "fall", "land"):
            frames = [surveyor_art(pose, f) for f in range(2)]
            assert frames[0].tobytes() != frames[1].tobytes(), pose
            for sprite in frames:
                assert sprite.size == (32, 48) and sprite.getbbox() is not None
        print(f"PRISMA: exact pixels + two-pixel edge/corner extrusion verified; 240 tiles, {sum(count for _, count in POSES)} actor frames; legacy 18 pixels and terrain PNG bytes pinned")
        return
    OUT.mkdir(parents=True, exist_ok=True)
    info = PngImagePlugin.PngInfo()
    info.add_text("Description", "Original procedural Vesperwake Saltglass pixel art; generated by tools/generate_prisma_atlas.py. No third-party game assets.")
    for name, im in assets.items():
        im.save(OUT / name, pnginfo=info, optimize=False)
        print(f"{name}: {im.width}x{im.height}, {(OUT / name).stat().st_size} bytes")


if __name__ == "__main__":
    main()
