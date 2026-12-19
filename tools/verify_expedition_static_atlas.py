#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Verify the exact original Astra #149 atlas pixels and shared native layout."""
from gzip import compress, decompress
from hashlib import sha256
from pathlib import Path
from struct import unpack
import argparse

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets"
PNG = ASSETS / "prisma"
PACKED = ROOT / "app/src/eidolithExpedition/assets/eidolith/expedition_atlas.bin"
PINS = (
    ("terrain", 448, 420, "38d4c4a7b30cdcfa10b338a70564f36a6d6afe8e83eb7ce2e926d9eee86804f3",
     "bd1b94794ea5fa2c1dfb7e988467b30062464f9e7767039200fab4981c78f63e"),
    ("surveyor", 324, 156, "fa5cbdb70817d36f3af44488cd309be303a6f4261bfa82f083da97bd858e18ba",
     "0fe8aa4299f8661e948c244f69ae62351ca34a71e7d8d0807d33b342fd22ea37"),
)
GZIP = "bd2d8cc9b13dfaab78ae0919a5cc6ee42a025d72c6e4ae696b420fe6be1a6104"
STATIC = "5697443b2e2e24f4fe48374af93350122fdf49f6989751a8c05a5ce59a04cd65"
FRAME = 512 * 4
LIMIT = 512 * 468 * 4

def require(ok, why):
    if not ok:
        raise ValueError(why)

def parse(path, w, h, png_pin, rgba_pin):
    from PIL import Image
    png = path.read_bytes()
    require(sha256(png).hexdigest() == png_pin, f"Source identity: {path.name}")
    require(unpack(">IIBBBBB", png[16:29]) == (w, h, 8, 6, 0, 0, 0), f"IHDR: {path.name}")
    with Image.open(path) as im:
        require(im.mode == "RGBA", f"Source is not straight RGBA: {path.name}")
        rgba = im.tobytes()
    require(len(rgba) == w*h*4 and sha256(rgba).hexdigest() == rgba_pin, f"Pixel identity: {path.name}")
    return rgba

def validate(blob, terrain, hero):
    require(len(blob) == 22598 and sha256(blob).hexdigest() == GZIP, "Compressed payload identity")
    raw = decompress(blob)
    require(len(raw)+FRAME == LIMIT and sha256(raw).hexdigest() == STATIC, "Static payload identity")
    require(raw[:len(terrain)] == terrain, "Terrain or gutter bytes changed")
    require(raw[len(terrain):len(terrain)+len(hero)] == hero, "Surveyor bytes changed")
    require(raw[len(terrain)+len(hero):] == bytes(1600), "Nonzero or wrong-sized padding")

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--regenerate", action="store_true", help="Require Python/zlib result to match the committed gzip identity before writing.")
    args = parser.parse_args()
    terrain, hero = [parse(PNG / f"{name}_atlas.png", *pin) for name, *pin in PINS]
    if args.regenerate:
        generated = compress(terrain+hero+bytes(1600), mtime=0)
        validate(generated, terrain, hero)
        PACKED.parent.mkdir(parents=True, exist_ok=True)
        PACKED.write_bytes(generated)
    blob = PACKED.read_bytes()
    validate(blob, terrain, hero)
    for invalid in (blob[:-1], blob+b"\0", blob[:20]+bytes([blob[20]^1])+blob[21:]):
        try:
            validate(invalid, terrain, hero)
        except ValueError:
            pass
        else:
            raise AssertionError("Corrupt atlas admitted")
    print("EXPEDITION_STATIC_ATLAS_PASS exact source pixels, gutters, order, padding; three corruption cases rejected")

if __name__ == "__main__":
    main()
