#!/usr/bin/env python3
"""Check the fixed Tiny seed-3 developer gallery SVG against its geometry."""
import argparse
import hashlib
from pathlib import Path
import xml.etree.ElementTree as ET

NAMES = {"s": "http://www.w3.org/2000/svg"}
SHA256 = "8bc26cfff5fed8e388eaaddf70b980a88ef428ccb4fab1994c9c29712e25e0c9"
PALETTE = ("#191629", "#64506c", "#302645", "#755eaa", "#e1a870")
COLS, ROWS, LEFT, TOP, UNIT = 41, 33, 53, 102, 12
X0, Y0 = 142, 0


def require(condition, why):
    if not condition:
        raise ValueError(why)


def verify(path):
    require(path.is_file() and not path.is_symlink() and path.stat().st_size <= 256_000,
            "expected a bounded regular SVG")
    # The fixed local generator never emits DTD, CDATA or external resources.
    raw = path.read_bytes()
    require(b"<!" not in raw, "unexpected XML directive")
    root = ET.fromstring(raw)
    require(root.tag == "{http://www.w3.org/2000/svg}svg" and
            root.get("viewBox") == "0 0 598 626" and root.get("width") == "598" and
            root.get("height") == "626" and "not a gameplay map" in root.get("aria-label", ""),
            "wrong developer frame or disclosure")
    cells = [r for r in root.findall("s:rect", NAMES) if "data-cell" in r.attrib]
    require(len(cells) == COLS * ROWS, "wrong terrain coverage")
    values = bytearray()
    for i, r in enumerate(cells):
        x, y = LEFT + i % COLS * UNIT, TOP + i // COLS * UNIT
        require((r.get("data-cell"), r.get("x"), r.get("y"), r.get("width"), r.get("height")) ==
                tuple(map(str, (i, x, y, UNIT, UNIT))), f"misplaced terrain cell {i}")
        values.append(PALETTE.index(r.get("fill")))
    require(hashlib.sha256(values).hexdigest() == SHA256, "terrain differs from pinned preview")

    def tile(x, y):
        require(X0 <= x < X0 + COLS and Y0 <= y < Y0 + ROWS, "path leaves sampled crop")
        return values[(y - Y0) * COLS + x - X0]

    def pair(x, y):
        require(tile(x, y) == 0 and tile(x, y - 1) == 0, "insufficient swept headroom")

    lines = root.findall("s:polyline", NAMES)
    require(len(lines) == 2 and lines[0].get("points") == lines[1].get("points"),
            "expected one centerline with a contrasting halo")
    points = []
    for item in lines[0].get("points", "").split():
        x, y = map(int, item.split(","))
        dx, dy = x - (LEFT + UNIT // 2), y - (TOP + UNIT // 2)
        require(dx % UNIT == dy % UNIT == 0, "route isn't drawn on tile centers")
        points.append((X0 + dx // UNIT, Y0 + dy // UNIT))
    require(len(points) == len(set(points)) == 38 and points[0] == (180, 4) and
            points[-1] == (143, 23), "unexpected endpoints or step count")
    for x, y in points:
        pair(x, y)
        require(tile(x, y + 1) != 0, "unproven footing")
    for leg in (points, list(reversed(points))):
        for (ax, ay), (bx, by) in zip(leg, leg[1:]):
            require(abs(ax - bx) == 1 and abs(ay - by) <= 1, "unsupported graph step")
            for y in range(min(ay, by), max(ay, by) + 1):
                pair(ax if by < ay else bx, y)
    require(tile(143, 24) == 4, "missing adjacent Lumen")
    marks = root.findall("s:circle", NAMES)
    require([(m.get("cx"), m.get("cy")) for m in marks] == [("515", "156"), ("71", "384")],
            "missing start or face marker")
    square = [r for r in root.findall("s:rect", NAMES) if r.get("stroke") == "#fff0c6"]
    require(len(square) == 1 and square[0].get("x") == "66" and square[0].get("y") == "391",
            "missing distinct Lumen marker")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("svg", type=Path)
    args = parser.parse_args()
    try:
        verify(args.svg)
    except (OSError, ValueError, ET.ParseError) as error:
        parser.error(str(error))
    print("TINY_GALLERY_SVG_VERIFY_PASS: 1353 pinned cells, 37 steps in both directions, three distinct markers")


if __name__ == "__main__":
    main()
