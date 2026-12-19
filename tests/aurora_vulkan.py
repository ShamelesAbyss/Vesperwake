# SPDX-License-Identifier: Apache-2.0
"""Run after tests/aurora.cpp on the same route. One pipeline and allocation."""
import contextlib
from pathlib import Path
import sys
from eidolith_shale_vulkan import dispatch

def route(folder):
    for n in range(1, 41):
        packet = (folder / f"frame-{n}.bin").read_bytes()
        output = (folder / f"layer-{n}.bin").read_bytes()
        if len(packet) != (4 + 34 * 22) * 4 or len(output) != 768 * 480 * 4:
            raise ValueError("wrong route dimensions")
        yield packet + bytes(len(output)), packet + output

if __name__ == "__main__":
    shader, directory = map(Path, sys.argv[1:])
    with contextlib.ExitStack() as stack:
        dispatch(stack, shader.read_bytes(), *next(route(directory)),
                 groups=(96, 60), route=route(directory))
