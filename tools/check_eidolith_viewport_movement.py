#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Host-only movement negative control made from the disposable Vulkan replay."""
import argparse
from pathlib import Path
import struct
import subprocess
import tempfile


WIDTH, HEIGHT = 137, 73
COLS, ROWS = 25, 46
WORD_COUNT = 7 + (COLS + 1) + (ROWS + 1) + COLS * ROWS + 2 * 4
MATERIAL_START = 7 + (COLS + 1) + (ROWS + 1)


def read_exact(path, size):
    with path.open("rb") as stream:
        data = stream.read(size + 1)
    if len(data) != size:
        raise ValueError(f"{path.name}: expected exactly {size} bytes")
    return data


def read_words(path):
    words = list(struct.unpack(f"<{WORD_COUNT}i", read_exact(path, 4 * WORD_COUNT)))
    if words[:4] != [WIDTH, HEIGHT, COLS, ROWS] or words[6] != 2:
        raise ValueError(f"{path.name}: fixture shape changed")
    return words


def movement_only(before, after):
    # The captured viewport moved six rows, but the two shader packets project
    # into one fixed world-space camera. Preserve that camera and both scissors.
    x0, y0 = before[4:6]
    x1, y1 = after[4:6]
    shift = y1 - y0
    if x0 != x1 or shift != 6:
        raise ValueError("expected six-row viewport translation only")
    y_start = 7 + COLS + 1
    by, ay = before[y_start:MATERIAL_START], after[y_start:MATERIAL_START]
    if before[7:y_start] != after[7:y_start] or by[shift:] != ay[:ROWS + 1 - shift]:
        raise ValueError("shared tiles do not have the same fixed-camera edges")
    # One offscreen neighbor is needed for the upper-edge highlight; the
    # before/after captures must both contain it and the full rendered region.
    if ay[1] >= 0 or by[-1] < HEIGHT:
        raise ValueError("camera reaches a nonshared boundary or missing neighbor")
    first = before[MATERIAL_START:MATERIAL_START + COLS * ROWS]
    second = after[MATERIAL_START:MATERIAL_START + COLS * ROWS]
    if any(not 0 <= kind <= 6 for kind in first + second):
        raise ValueError("unexpected material identifier")
    overlap = (ROWS - shift) * COLS
    world_aligned_first = first[shift * COLS:]
    if not any(a != b for a, b in zip(world_aligned_first, second[:overlap])):
        raise ValueError("input pair lost its real changed-world positive control")
    # This frame is deliberately synthetic: discard real edits and use before
    # coverage for every shared WORLD cell. Unseen offscreen tail is left intact.
    second[:overlap] = world_aligned_first
    naive_clears = sum(a != 0 and b == 0 for a, b in zip(first, second))
    if naive_clears == 0:
        raise ValueError("negative control must fool naive local-index comparison")
    if any(a != b for a, b in zip(first[shift * COLS:], second[:overlap])):
        raise ValueError("synthetic movement changed shared-world cells")
    out = after.copy()
    out[MATERIAL_START:MATERIAL_START + COLS * ROWS] = second
    return out, naive_clears


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("staged", type=Path, help="directory with live-{0,1}.{words,rgba}")
    parser.add_argument("runner", type=Path, help="existing compiled eidolith_viewport_vulkan runner")
    parser.add_argument("shader", type=Path, help="existing compiled viewport compute SPIR-V")
    args = parser.parse_args()

    before = args.staged / "live-0.words"
    after = args.staged / "live-1.words"
    oracle_before = args.staged / "live-0.rgba"
    oracle_after = args.staged / "live-1.rgba"
    if read_exact(oracle_before, WIDTH * HEIGHT * 4) == read_exact(oracle_after, WIDTH * HEIGHT * 4):
        raise ValueError("input pair lost its different after-image")
    words, naive_clears = movement_only(read_words(before), read_words(after))

    with tempfile.TemporaryDirectory(prefix="eidolith-movement-") as tmp:
        synthetic = Path(tmp) / "synthetic-movement.words"
        synthetic.write_bytes(struct.pack(f"<{WORD_COUNT}i", *words))
        command = [args.runner.resolve(), args.shader.resolve(), synthetic]
        subprocess.run([*command, oracle_before.resolve()], check=True, timeout=15)
        negative = subprocess.run(
            [*command, oracle_after.resolve()], capture_output=True, text=True, timeout=15
        )
        if negative.returncode == 0 or "Viewport differs at" not in negative.stdout + negative.stderr:
            raise ValueError("movement-only viewport did not reject the real mined image")
    print("EIDOLITH_SYNTHETIC_MOVEMENT_VULKAN_PASS: 10001 exact pixels; "
          f"0 shared-world edits; rejected {naive_clears} naive index clears and the mined oracle")


if __name__ == "__main__":
    main()
