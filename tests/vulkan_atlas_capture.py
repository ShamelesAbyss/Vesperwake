#!/usr/bin/env python3
"""Capture a qualified four-layer CPU Vulkan readback; never a gameplay screenshot."""
import hashlib
from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import zlib

from terrain_atlas_reference import atlas_bytes

GRIDS=(
    ("0011010022242333"),
    ("1101012222344445"),
    ("0001122223344555"),
    ("1010121223434545"),
)


def chunk(name, payload):
    return struct.pack(">I",len(payload))+name+payload+struct.pack(">I",zlib.crc32(name+payload))


def png_from_readback(raw):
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
    return (b"\x89PNG\r\n\x1a\n"+
        chunk(b"IHDR",struct.pack(">IIBBBBB",256,256,8,6,0,0,0))+
        chunk(b"tEXt",b"Scope\0CPU Vulkan terrain-atlas fixture; not gameplay")+
        chunk(b"IDAT",zlib.compress(b"".join(rows),9))+chunk(b"IEND",b""))


def main():
    if len(sys.argv)!=4:
        raise SystemExit("usage: vulkan_atlas_capture.py VULKAN_READBACK BATCH_SHADER_SPV NEW_CAPTURE.png")
    command,shader=(Path(arg).resolve(strict=True) for arg in sys.argv[1:3])
    tiles=[[int(value) for value in grid] for grid in GRIDS]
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
    png=png_from_readback(capture.stdout)
    with Path(sys.argv[3]).open("xb") as image:
        image.write(png)
    print("VULKAN_ATLAS_CAPTURE_PASS: qualified driver readback; corrupted oracle emitted no bytes; not gameplay")
    print("Readback SHA-256:",hashlib.sha256(capture.stdout).hexdigest())
    print("PNG SHA-256:",hashlib.sha256(png).hexdigest())


if __name__=="__main__":
    main()
