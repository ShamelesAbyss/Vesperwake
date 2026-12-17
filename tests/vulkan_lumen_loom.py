#!/usr/bin/env python3
"""Opt-in all-octet/all-position CPU Vulkan parity; not Android or rendering QA."""
import argparse
import hashlib
from pathlib import Path
import subprocess
import tempfile

from lumen_loom_reference import atlas_bytes, decode, INVALID, texel

SIZE = 4 * 32 * 32 * 4
MARKER = b"4096 exact RGBA8 pixels (four atlas layers, one dispatch)"


def reference_invariants():
    allowed = {16 * level + material for level in range(9)
               for material in (0, 1, 2, 3, 4, 5, 8)}
    assert len(allowed) == 63
    for code in range(256):
        assert (decode(code) is not None) == (code in allowed)
        for x, y in ((0, 0), (4, 4), (9, 9), (31, 31)):
            color = texel(code, x, y)
            assert (color != INVALID) == (code in allowed)
            assert color[3] == 255
            if code in allowed and code < 128:
                following = texel(code + 16, x, y)
                assert all(a < b for a, b in zip(color[:3], following[:3]))
    # Separate fixed AA-free palette anchors, including valid maximum level.
    assert texel(0, 0, 0) == bytes((12, 9, 29, 255))
    assert texel(8, 0, 0) == bytes((28, 22, 58, 255))
    assert texel(0x84, 4, 4) == bytes((190, 114, 237, 255))
    for bad_value in (0x09, 0x86, 0x8F, 0x90, 0xFF):
        assert texel(bad_value, 0, 0) == INVALID
    for wrong in (-1, 256, False):
        try:
            decode(wrong)
        except ValueError:
            continue
        raise AssertionError("out-of-range/non-integer reference cell was accepted")
    for wrong in ((bytes(16),) * 3, (bytes(16),) * 3 + (bytes(15),)):
        try:
            atlas_bytes(wrong)
        except ValueError:
            continue
        raise AssertionError("malformed reference layer was accepted")


def run(readback, spv, oracle, expected, inputs, rejection=None):
    oracle.write_bytes(expected)
    cmd = [readback, "--batch", spv, oracle,
           *(v.hex() if isinstance(v, bytes) else v for v in inputs), "--rgba-stdout"]
    result = subprocess.run(cmd, capture_output=True, timeout=20)
    if any(s in result.stderr for s in (b"VUID-", b"Validation Error", b"SYNC-HAZARD")):
        raise RuntimeError(result.stderr.decode(errors="replace"))
    if rejection is None:
        if result.returncode != 0 or result.stdout != expected or MARKER not in result.stderr:
            raise RuntimeError(f"Readback refused or diverged: {result.stderr!r}")
    elif result.returncode != 1 or result.stdout or rejection not in result.stderr:
        raise RuntimeError(f"Expected no bytes with {rejection!r}: {result.stderr!r}")
    return result.stdout


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("readback", type=Path)
    p.add_argument("shader", type=Path)
    a = p.parse_args()
    a.readback = a.readback.resolve(strict=True)
    a.shader = a.shader.resolve(strict=True)
    reference_invariants()
    digest = hashlib.sha256()
    exercised = [set() for _ in range(64)]
    with tempfile.TemporaryDirectory(prefix="vesper-lumen-loom-") as tmp:
        oracle = Path(tmp) / "expected.rgba"
        for shift in range(64):
            for group in range(4):
                grid = [bytes((group*64 + lane + shift) % 256 for lane in range(16*j, 16*(j+1)))
                        for j in range(4)]
                for j, layer in enumerate(grid):
                    for k, byte in enumerate(layer):
                        exercised[j*16+k].add(byte)
                expected = atlas_bytes(grid)
                if len(expected) != SIZE:
                    raise RuntimeError("invalid oracle size")
                digest.update(run(a.readback, a.shader, oracle, expected, grid))
        assert all(len(values) == 256 for values in exercised)
        # Deliberately mutate correct third-layer pixels, truncate reference, and change grid input.
        grid = tuple(bytes([octet]) * 16 for octet in (0, 8, 0x84, 0xFF))
        good = atlas_bytes(grid)
        bad = bytearray(good)
        bad[8192 + 19] ^= 1
        run(a.readback, a.shader, oracle, bad, grid, b"readback mismatch at byte 8211")
        run(a.readback, a.shader, oracle, good[:-1], grid, b"invalid oracle length")
        run(a.readback, a.shader, oracle, good, (grid[1], grid[0], *grid[2:]), b"readback mismatch at byte 0")
        run(a.readback, a.shader, oracle, good, (grid[0], "0g" * 16, *grid[2:]), b"non-hex digit")
        run(a.readback, a.shader, oracle, good, ("00" * 15, *grid[1:]), b"exactly 32 hex digits")
    print("LUMEN_LOOM_PASS CPU Vulkan: 256 octets x 64 distinct positions/layers; 1,048,576 exact RGBA8 pixels")
    print("63 valid packed cells / 193 diagnostic sentinels; all levels and palette anchors checked")
    print("Matched driver RGBA SHA-256:", digest.hexdigest())
    print("Byte-flipped, truncated, swapped-layer, malformed-hex and wrong-grid-length cases emitted no bytes")


if __name__ == "__main__":
    main()
