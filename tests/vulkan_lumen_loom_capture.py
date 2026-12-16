#!/usr/bin/env python3
"""Write a verified Lumen Loom terrain contact sheet; not Android or gameplay."""
import argparse
import hashlib
from pathlib import Path
import tempfile

from lit_terrain_manifest import load_lit_manifest
from lumen_loom_reference import atlas_bytes
from vulkan_atlas_capture import png_from_readback
from vulkan_lumen_loom import run


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("readback",type=Path)
    parser.add_argument("shader",type=Path)
    parser.add_argument("manifest",type=Path)
    parser.add_argument("output",type=Path)
    parser.add_argument("--expect-source",required=True)
    options=parser.parse_args()
    # Bound and validate data before invoking even the selected local software oracle.
    try:
        atlas=load_lit_manifest(options.manifest,options.expect_source)
    except (OSError,ValueError) as exc:
        parser.error(str(exc))
    readback,shader=(p.resolve(strict=True) for p in (options.readback,options.shader))
    layers=tuple(grid.samples for grid in atlas.grids)
    expected=atlas_bytes(layers)
    with tempfile.TemporaryDirectory(prefix="vw-lumen-loom-capture-") as temp:
        oracle=Path(temp)/"rgba.bin"
        actual=run(readback,shader,oracle,expected,layers)
        wrong=bytearray(expected)
        wrong[8192+19]^=1
        run(readback,shader,oracle,wrong,layers,b"readback mismatch at byte 8211")
    picture=png_from_readback(actual,atlas)
    with options.output.open("xb") as handle:
        handle.write(picture)
    print("LUMEN_LOOM_CAPTURE_PASS: 4096 real field-derived pixels matched; wrong oracle emitted no bytes; not gameplay")
    print("Declared source:",atlas.source_commit)
    print("Manifest SHA-256:",atlas.sha256)
    print("RGBA SHA-256:",hashlib.sha256(actual).hexdigest())
    print("PNG SHA-256:",hashlib.sha256(picture).hexdigest())


if __name__=="__main__":
    main()
