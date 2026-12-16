#!/usr/bin/env python3
"""Capture a qualified four-layer CPU Vulkan readback; never a gameplay screenshot."""
import argparse
import hashlib
from pathlib import Path
import struct
import subprocess
import tempfile
import zlib

from terrain_atlas_reference import atlas_bytes
from terrain_atlas_manifest import load_manifest

GRIDS=(
    ("0011010022242333"),
    ("1101012222344445"),
    ("0001122223344555"),
    ("1010121223434545"),
)


def chunk(name, payload):
    return struct.pack(">I",len(payload))+name+payload+struct.pack(">I",zlib.crc32(name+payload))


def png_from_readback(raw, manifest=None):
    # Tile-aligned 2×2 contact sheet with nearest-neighbor 4× display scale.
    if len(raw)!=4*32*32*4:
        raise ValueError("four exact RGBA8 32×32 layers required")
    rows=[]
    for y in range(64):
        layer_y,y_in_layer=divmod(y,32)
        row=[b"\0"]
        for layer_x in range(2):
            layer=2*layer_y+layer_x
            offset=layer*4096+y_in_layer*128
            row.extend(raw[i:i+4]*4 for i in range(offset,offset+128,4))
        rows.extend([b"".join(row)]*4)
    provenance=b"" if manifest is None else (
        chunk(b"tEXt",f"DeclaredSourceCommit\0{manifest.source_commit}".encode("ascii"))+
        chunk(b"tEXt",f"TerrainManifestSHA256\0{manifest.sha256}".encode("ascii")))
    return (b"\x89PNG\r\n\x1a\n"+
        chunk(b"IHDR",struct.pack(">IIBBBBB",256,256,8,6,0,0,0))+
        chunk(b"tEXt",b"Scope\0CPU Vulkan terrain-atlas fixture; not gameplay")+provenance+
        chunk(b"IDAT",zlib.compress(b"".join(rows),9))+chunk(b"IEND",b""))


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("readback",type=Path)
    parser.add_argument("shader",type=Path)
    parser.add_argument("output",type=Path)
    parser.add_argument("--manifest",type=Path)
    parser.add_argument("--expect-source")
    parser.add_argument("--expect-switchback-reopen",action="store_true")
    options=parser.parse_args()
    if (options.manifest is None)!=(options.expect_source is None):
        parser.error("--manifest and --expect-source must be supplied together")
    if options.expect_switchback_reopen and options.manifest is None:
        parser.error("--expect-switchback-reopen requires the pinned manifest")
    manifest=None
    if options.manifest is not None:
        try:
            manifest=load_manifest(options.manifest,options.expect_source,
                                   switchback_reopen=options.expect_switchback_reopen)
        except (OSError,ValueError) as exc:
            parser.error(str(exc))
    command,shader=(f.resolve(strict=True) for f in (options.readback,options.shader))
    tiles=(tuple(g.tiles for g in manifest.grids) if manifest is not None else
           tuple(bytes(map(int,g)) for g in GRIDS))
    oracle_bytes=b"".join(atlas_bytes([grid[i:i+4] for i in range(0,16,4)]) for grid in tiles)
    with tempfile.TemporaryDirectory(prefix="vw-atlas-capture-") as out:
        oracle=Path(out)/"check.rgba"
        args=[command,"--batch",shader,oracle,*(bytes(grid).hex() for grid in tiles),"--rgba-stdout"]
        oracle.write_bytes(oracle_bytes)
        capture=subprocess.run(args,capture_output=True,timeout=20,check=False)
        diagnostics=capture.stderr.decode("utf-8",errors="replace")
        if (capture.returncode or capture.stdout!=oracle_bytes or "4096 exact RGBA8 pixels" not in diagnostics or
            "VUID-" in diagnostics or "Validation Error" in diagnostics):
            raise RuntimeError(f"Vulkan capture was not qualified: {diagnostics}")
        changed=bytearray(oracle_bytes)
        changed[8192]^=1
        oracle.write_bytes(changed)
        rejected=subprocess.run(args,capture_output=True,timeout=20,check=False)
        if rejected.returncode!=1 or rejected.stdout or b"readback mismatch at byte 8192" not in rejected.stderr:
            raise RuntimeError("a wrong oracle did not produce the expected no-output rejection")
    png=png_from_readback(capture.stdout,manifest)
    with options.output.open("xb") as image:
        image.write(png)
    print("VULKAN_ATLAS_CAPTURE_PASS: qualified driver readback; corrupted oracle emitted no bytes; not gameplay")
    if manifest is not None:
        print("Declared source pin matched:",manifest.source_commit)
        print("Input manifest SHA-256:",manifest.sha256)
    print("Readback SHA-256:",hashlib.sha256(capture.stdout).hexdigest())
    print("PNG SHA-256:",hashlib.sha256(png).hexdigest())


if __name__=="__main__":
    main()
