#!/usr/bin/env python3
"""Derive two only-on-host Kotlin copies for reproducible rain growth evidence."""
import argparse
import hashlib
from pathlib import Path
import re

BASELINE = "51749da7bd3da1d03f223af5ebfd2e54fe6b79c4"


def source(path):
    if path.is_symlink() or not path.is_file() or path.stat().st_size > 131_072:
        raise ValueError("expected one regular Kotlin source under 128 KiB")
    return path.read_bytes()


def replace_once(text, old, new):
    if text.count(old) != 1:
        raise ValueError(f"source anchor changed: {old}")
    return text.replace(old, new)


def instrument(text):
    text = replace_once(
        text, "    private fun regrowMossInRain()",
        "    var regrowthSurfaceCalls=0L; private set\n"
        "    private var countRegrowth=false\n"
        "    private fun regrowMossInRain()",
    )
    text = replace_once(
        text, "if (clockTicks % HZ == 0L) regrowMossInRain()",
        "if (clockTicks % HZ == 0L) {\n"
        "            countRegrowth=true\n"
        "            try { regrowMossInRain() } finally { countRegrowth=false }\n"
        "        }",
    )
    return replace_once(text, "    private fun surface(x: Int): Int {",
                        "    private fun surface(x: Int): Int {\n"
                        "        if(countRegrowth) regrowthSurfaceCalls++")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("baseline", type=Path)
    parser.add_argument("candidate", type=Path)
    parser.add_argument("scratch", type=Path, help="new working directory, must not exist")
    args = parser.parse_args()
    try:
        original = source(args.baseline)
        if hashlib.sha1(f"blob {len(original)}\0".encode() + original).hexdigest() != BASELINE:
            raise ValueError(f"baseline source does not match Git blob {BASELINE}")
        new = instrument(source(args.candidate).decode("utf-8"))
        before = original.decode("utf-8")
        old = before[:before.index("enum class MineResult")] + before[before.index("class Sandbox(val seed"):]
        old = instrument(re.sub(r"\bSandbox\b", "RegrowthReference", old))
        args.scratch.mkdir(mode=0o700)
        for name, body in (("RegrowthReference.kt", old), ("Sandbox.kt", new)):
            with (args.scratch / name).open("x", encoding="utf-8") as out:
                out.write(body)
    except (OSError, ValueError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
