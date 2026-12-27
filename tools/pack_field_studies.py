#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Pack one unmodified looping east-facing body clip per WLD1 species.
Uses only the shipped atlas and its index. No network or image libraries.
Pass --tree PATH to recheck Foundry blob identities against a git tree export.
"""
import argparse
import csv
import json
import re
import struct
import zlib
from pathlib import Path

BASE = Path(__file__).resolve().parents[1]
CPP = BASE / 'app/src/main/cpp'
OUTPUT = BASE / 'app/src/main/assets/field_studies.bin'


def pack(tree_path):
    actors = json.loads((BASE / 'tools/foundry-packs.json').read_text())
    table = (CPP / 'foundry_cells.inc').read_text()
    labels = list(csv.reader((BASE / 'docs/FOUNDRY_RUNTIME.tsv').read_text().splitlines(), delimiter='\t'))[1:]
    assert re.search(r'width=1792, height=2048', table)
    cells, tracks, bodies = [
        [tuple(map(int, row.split(','))) for row in re.findall(r'\{(.*?)\}', block)]
        for block in re.findall(r'constexpr .*?=\{([\s\S]*?)\};', table)[:3]
    ]
    assert len(actors) == len(bodies) == 40
    if tree_path:
        tree = json.loads(tree_path.read_text(encoding='utf-8-sig'))
        assert not tree['truncated']
        blobs = {row['path']: row['sha'] for row in tree['tree'] if row['type'] == 'blob'}
        assert all(blobs[path] == sha for _, _, path, sha, _ in actors)
        print('40 archive identities match', tree['sha'])
    sheet = zlib.decompress((CPP / 'foundry.rgba.z').read_bytes())
    assert len(sheet) == 1792 * 1536 * 4
    offsets, data = [0], bytearray()
    for index, (kind, name, *_rest) in enumerate(actors):
        assert kind == index+4
        idle, travel = bodies[index][:2]
        # Prefer a true loop over restarting a one-off. Show migratory
        # moths and owls on the wing, as recorded by the FLT1 report.
        track = travel if kind in (20, 28) or not tracks[idle][3] else idle
        start, count, _, loop = tracks[track]
        assert labels[track][:2] == [str(kind), name]
        assert loop and 2 <= count <= 12
        raw = bytearray(struct.pack('>BBH', kind, count, len(name)) + name.encode('ascii'))
        prev = 0
        for x, y, w, h, dx, dy, end in cells[start:start+count]:
            assert 0 < w <= 48 and 0 < h <= 48 and prev < end <= 4000
            assert 0 <= x <= 1792-w and 512 <= y <= 2048-h
            raw.extend(struct.pack('>BBbbH', w, h, dx, dy, end))
            for r in range(y-512, y-512+h):
                left = (r*1792+x)*4
                raw.extend(sheet[left:left+w*4])
            prev = end
        assert len(raw) <= 32768
        data.extend(zlib.compress(raw, 9))
        offsets.append(len(data))
    assert len(data) <= 240000
    return struct.pack('>4s41I', b'FBS1', *offsets) + data


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    parser.add_argument('--tree', type=Path)
    opts = parser.parse_args()
    packed = pack(opts.tree)
    if opts.check:
        if OUTPUT.read_bytes() != packed:
            raise SystemExit('Run tools/pack_field_studies.py to refresh the field bestiary')
    else:
        OUTPUT.write_bytes(packed)
    print('40 looping field studies,', len(packed), 'bytes')
