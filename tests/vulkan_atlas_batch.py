#!/usr/bin/env python3
"""Check actual CPU Vulkan array-layer readback in the opt-in batched test."""
import hashlib
from pathlib import Path
import subprocess
import sys
import tempfile
from terrain_atlas_reference import atlas_bytes


def pixels(tiles):
    return atlas_bytes([list(tiles[i:i + 4]) for i in range(0, 16, 4)])


def main():
    if len(sys.argv) != 3:
        raise SystemExit("usage: vulkan_atlas_batch.py VULKAN_READBACK BATCH_SHADER_SPV")
    readback, shader = (Path(arg).resolve(strict=True) for arg in sys.argv[1:])
    cases = [
        tuple(bytes((i * 3 + j * 5) % 6 for i in range(16)) for j in range(4)),
        (bytes(16), bytes([4]) * 16, bytes([254]) * 16, bytes(range(16))),
        tuple(bytes(range(i, i + 16)) for i in (32, 96, 160, 240)),
    ]
    if not all(len(set(grids)) == 4 for grids in cases):
        raise RuntimeError("batch inputs must be four distinct grids")
    matrix = hashlib.sha256()
    with tempfile.TemporaryDirectory(prefix="vesper-vk-batch-") as tmp:
        oracle = Path(tmp) / "batch.rgba"

        def run(expected, grids, code, diagnostic):
            oracle.write_bytes(expected)
            cmd = [readback, "--batch", shader, oracle,
                   *(grid.hex() if isinstance(grid, bytes) else grid for grid in grids)]
            result = subprocess.run(cmd, text=True, capture_output=True, timeout=15)
            output = result.stdout + result.stderr
            if ("Validation Error" in output or "VUID-" in output or
                    result.returncode != code or diagnostic not in output):
                raise RuntimeError(f"batch result {result.returncode}, expected {diagnostic}: {output}")

        for grids in cases:
            expected = b"".join(map(pixels, grids))
            matrix.update(expected)
            run(expected, grids, 0, "4096 exact RGBA8 pixels (four atlas layers, one dispatch)")
        grids = cases[1]
        a, b, c, d = map(pixels, grids)
        run(b + a + c + d, grids, 1, "readback mismatch at byte 0")
        corrupt = bytearray(a + b + c + d)
        corrupt[2 * 4096 + 11] ^= 1
        run(corrupt, grids, 1, "readback mismatch at byte 8203")
        run(a + b + c + d, (*grids[:3], "g" * 32), 1, "non-hex digit")

    print("Software Vulkan batch: three runs, four layers per dispatch, 12,288 exact RGBA8 pixels.")
    print(f"Matched reference bytes SHA-256: {matrix.hexdigest()}")
    print("Swapped layers, a changed third-layer byte and malformed inputs were rejected.")


if __name__ == "__main__":
    main()
