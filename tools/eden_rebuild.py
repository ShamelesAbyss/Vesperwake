#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Rebuild the base art in an empty tree and compare decoded pixels and frame indices.

python tools/eden_rebuild.py [--apk path/to/game.apk] [--export new-directory]
Only the two generator sources enter the empty tree. No sheets or index are inputs.
The Foundry creature archive is a separate authored dependency, not part of this bake.
"""
import argparse
import gzip
import hashlib
import io
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import zipfile

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
MAIN = Path("app/src/main")
ART = MAIN / "assets/prisma"
INDEX = MAIN / "java/com/shamelessabyss/vesperwake/FenArt.kt"
PAGES = ("surveyor_atlas.png", "terrain_atlas.png", "lanternfen.rgba.gz")


def pixels(name, data, raw=False):
    if name.endswith(".gz"):
        if not raw:
            with gzip.GzipFile(fileobj=io.BytesIO(data)) as stream:
                data = stream.read(512*512*4+1)
        if len(data) != 512*512*4:
            raise ValueError("wrong Lanternfen size")
        return (512, 512), data
    with Image.open(io.BytesIO(data)) as page:
        if page.format != "PNG" or page.mode != "RGBA" or max(page.size) > 2048:
            raise ValueError(f"unexpected atlas format for {name}")
        return page.size, page.tobytes()


def compare(name, expected, actual, source):
    if expected == actual:
        return
    (width, height), a = expected
    size, b = actual
    if size != (width, height):
        raise ValueError(f"{source} {name} has size {size}, expected {width} by {height}")
    i = next(i for i, (x, y) in enumerate(zip(a, b)) if x != y)
    x, y = (i // 4) % width, (i // 4) // width
    raise ValueError(f"{source} {name} first changed pixel ({x}, {y}) channel {'RGBA'[i%4]}")


def from_apk(package, name):
    path = "assets/prisma/" + name.removesuffix(".gz")
    with zipfile.ZipFile(package) as apk:
        matches = [f for f in apk.infolist() if f.filename in (path, "assets/prisma/"+name)]
        if len(matches) != 1 or matches[0].file_size > 4*1024*1024:
            raise ValueError(f"expected one bounded {path}")
        return pixels(name, apk.read(matches[0]), matches[0].filename.endswith(".rgba"))


def rebuild(directory):
    (directory / "tools").mkdir()
    (directory / ART).mkdir(parents=True)
    (directory / INDEX.parent).mkdir(parents=True)
    for name in ("generate_prisma_atlas.py", "lanternfen.py"):
        tool = directory / "tools" / name
        shutil.copyfile(ROOT / "tools" / name, tool)
        subprocess.run([sys.executable, "-I", "-B", str(tool)], cwd=directory, check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, help="also compare actual Android package entries")
    parser.add_argument("--export", type=Path, help="export reconstructed assets and Kotlin index to a new directory")
    args = parser.parse_args()
    if args.export and (args.export.exists() or args.export.is_symlink()):
        parser.error("--export must point to a new directory")
    with tempfile.TemporaryDirectory(prefix="vesperwake-eden-") as temp:
        tree = Path(temp)
        rebuild(tree)
        for name in PAGES:
            page = pixels(name, (tree / ART / name).read_bytes())
            target = ROOT / ART / name
            if target.exists():
                compare(name, page, pixels(name, target.read_bytes()), "repository")
            elif not args.export:
                raise FileNotFoundError(target)
            if args.apk:
                compare(name, page, from_apk(args.apk, name), "APK")
            print(name, page[0], hashlib.sha256(page[1]).hexdigest())
        index = ROOT / INDEX
        if index.exists() or not args.export:
            if (tree / INDEX).read_text(encoding="utf-8") != index.read_text(encoding="utf-8"):
                raise ValueError("FenArt.kt animation index differs from the generator")
        if args.export:
            args.export.mkdir()
            shutil.copytree(tree / "app", args.export / "app")
        print("EDEN_REBUILD_PASS 3 base atlases and FenArt.kt" +
              (" with APK pixel verification" if args.apk else ""))


if __name__ == "__main__":
    main()
