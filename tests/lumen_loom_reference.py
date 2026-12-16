"""Independent byte reference for the optional four-layer Lumen Loom palette."""
from dataclasses import dataclass

INVALID = bytes((255, 0, 255, 255))
# Row is the existing AIR/MOSS/EARTH/STONE/LUMEN/BEDROCK ordinal.
PALETTE = [(12, 9, 29), (46, 71, 61), (55, 35, 57), (38, 31, 57), (63, 42, 91), (23, 19, 38)]
LEVEL_STEP = [(3, 2, 7), (4, 7, 5), (7, 4, 6), (6, 5, 8), (9, 5, 10), (4, 4, 6)]


@dataclass(frozen=True)
class Cell:
    material: int
    sky: bool
    light: int


def decode(octet):
    if type(octet) is not int or not 0 <= octet <= 255:
        raise ValueError("packed cell must be an integer octet")
    high, low = divmod(octet, 16)
    is_sky, material = divmod(low, 8)
    if high > 8 or material not in range(6) or (is_sky and material):
        return None
    return Cell(material, bool(is_sky), high)


def texel(octet, x, y):
    state = decode(octet)
    if state is None:
        return INVALID
    column, dx = divmod(x, 8)
    row, dy = divmod(y, 8)
    fleck = (dx * 3 + dy * 5 + 2 * column + row) % 8 == 0
    accents = [(0, 0, 0)]
    if state.material == 0:
        if state.sky:
            accents.append((10, 9, 19))
            if fleck and dy < 5:
                accents.append((6, 4, 10))
    elif dy == 0:
        accents.append((13, 10, 16))
    elif state.material == 4 and abs(dx - 4) + abs(dy - 4) <= 2:
        accents.append((55, 32, 66))
    elif state.material == 1 and dy == 1:
        accents.append((17, 21, 12))
    elif fleck:
        accents.append((5, 4, 8))
    rgb = tuple(base + state.light * gain + sum(components) for base, gain, *components in
                zip(PALETTE[state.material], LEVEL_STEP[state.material], *accents))
    return bytes((*rgb, 255))


def layer_bytes(grid):
    if type(grid) is not bytes or len(grid) != 16:
        raise ValueError("each loom layer must be exactly 16 packed bytes")
    return b"".join(texel(grid[(y // 8) * 4 + x // 8], x, y)
                    for y in range(32) for x in range(32))


def atlas_bytes(grids):
    if len(grids) != 4:
        raise ValueError("exactly four loom layers required")
    return b"".join(map(layer_bytes, grids))
