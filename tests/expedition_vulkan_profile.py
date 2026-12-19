# SPDX-License-Identifier: Apache-2.0
"""Host-only Vulkan readback for the deterministic live Expedition profile."""
import contextlib
import struct
import sys
from pathlib import Path

import expedition_vulkan


def main():
    if len(sys.argv) != 3:
        raise SystemExit("usage: expedition_vulkan_profile.py FIXTURE_DIR SHADER_SPV")
    folder, shader = Path(sys.argv[1]), Path(sys.argv[2])
    bank = (folder / "assets.bin").read_bytes()
    paths = sorted(folder.glob("*.ews"), key=lambda item: item.stem)
    if len(paths) != 27:
        raise AssertionError(f"expected 27 route frames, found {len(paths)}")
    offset = 512 * 468 * 4
    pad = bytes(192 * 128 * 4)
    route = []
    for path in paths:
        row = path.with_suffix(".row").read_bytes()
        expected = path.with_suffix(".rgba").read_bytes()
        width, height = struct.unpack_from("<II", row, 56)
        if len(expected) != width * height * 4:
            raise AssertionError(f"bad reference size for {path.stem}")
        upload = (row + bank).ljust(offset, b"\0")
        route.append((upload + pad, upload + expected + pad[len(expected):], lambda _data: None))
    with contextlib.ExitStack() as stack:
        expedition_vulkan.dispatch(stack, shader.read_bytes(), route)
    print("EXPEDITION_VULKAN_PROFILE_PASS: 540 exact route readbacks")


if __name__ == "__main__":
    main()
