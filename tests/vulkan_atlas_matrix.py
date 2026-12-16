#!/usr/bin/env python3
"""Compare deterministic atlas fixtures with an already-built software Vulkan readback."""
import hashlib
from pathlib import Path
import subprocess
import sys
import tempfile

from terrain_atlas_reference import atlas_bytes

def main():
    if len(sys.argv)!=3:
        raise SystemExit("usage: vulkan_atlas_matrix.py VULKAN_READBACK SHADER_SPV")
    readback=Path(sys.argv[1]).resolve(strict=True)
    shader=Path(sys.argv[2]).resolve(strict=True)
    # Every byte-valued tile identity is exercised, plus every valid material at all positions.
    codes=sorted(range(256),key=lambda v: hashlib.sha256(b"vesper-atlas-542:" + bytes([v])).digest())
    fixtures=[bytes(codes[i:i+16]) for i in range(0,len(codes),16)]
    fixtures += [bytes([tile]*16) for tile in range(6)]
    manifest=hashlib.sha256()
    with tempfile.TemporaryDirectory() as t:
        oracle=Path(t)/"expected.rgba"
        for tiles in fixtures:
            grid=[list(tiles[i:i+4]) for i in range(0,16,4)]
            expected=atlas_bytes(grid)
            oracle.write_bytes(expected)
            manifest.update(tiles)
            manifest.update(expected)
            p=subprocess.run([readback,shader,oracle,tiles.hex()],
                             capture_output=True,text=True,timeout=15)
            output=p.stdout+p.stderr
            if ("Validation Error" in output or "VUID-" in output or p.returncode!=0 or
                    "software Vulkan, 1024 exact RGBA8 pixels (terrain atlas)" not in p.stdout):
                raise RuntimeError(f"atlas {tiles.hex()} failed: {p.stdout}\n{p.stderr}")
        bad_arg=subprocess.run([readback,shader,oracle,"g"*32],capture_output=True,text=True,timeout=15)
        if bad_arg.returncode!=1 or "non-hex digit" not in bad_arg.stderr:
            raise RuntimeError("invalid grid was not rejected")
        bad=bytearray(oracle.read_bytes()); bad[4]^=1; oracle.write_bytes(bad)
        mismatch=subprocess.run([readback,shader,oracle,fixtures[-1].hex()],
                                capture_output=True,text=True,timeout=15)
        if mismatch.returncode!=1 or "readback mismatch at byte 4" not in mismatch.stderr:
            raise RuntimeError("deliberately altered pixel was not rejected")
    print(f"Software Vulkan atlas matrix: {len(fixtures)} grids, {len(fixtures)*1024:,} exact RGBA8 pixels.")
    print(f"Input + matched reference SHA-256: {manifest.hexdigest()}")

if __name__=="__main__":
    main()
