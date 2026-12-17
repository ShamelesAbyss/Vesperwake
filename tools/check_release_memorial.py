#!/usr/bin/env python3
"""Verify that the preserved README memorial text survives unchanged in release notes."""
from hashlib import sha256
from pathlib import Path
import argparse
import re

MEMORIAL = re.compile(rb"(?m)^## In memory\n\n(?:[^\r\n]+\n)+(?=\n|\Z)")
PIN = "8d71c07f78d3d5ea579ae5093218503a8ff214bfd1f67fe6c81131e802e8a396"
MAX_DOCUMENT = 256 * 1024


def dedication(body):
    if len(body) > MAX_DOCUMENT or body.count(b"## In memory\n") != 1:
        raise ValueError("Expected one bounded, unambiguous memorial block")
    matches = MEMORIAL.findall(body)
    if len(matches) != 1:
        raise ValueError("Memorial block is missing or malformed")
    return matches[0]


def require_preserved(readme, release):
    original = dedication(readme)
    if original != dedication(release) or sha256(original).hexdigest() != PIN:
        raise ValueError("Memorial bytes differ from the preserved dedication")
    return PIN


def read(path):
    with path.open("rb") as file:
        return file.read(MAX_DOCUMENT + 1)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("readme", type=Path)
    parser.add_argument("notes", type=Path)
    args = parser.parse_args()
    try:
        print("GENESIS_RELEASE_MEMORIAL_BYTE_PASS", require_preserved(read(args.readme), read(args.notes)))
    except (OSError, ValueError) as error:
        parser.exit(1, f"Release memorial rejected: {error}\n")
