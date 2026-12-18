#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Resolve one visible candidate control; fail for ambiguity or invalid bounds."""
import argparse
import re
import xml.etree.ElementTree as ET

PACKAGE = 'com.shamelessabyss.vesperwake.preview.eidolithcandidate'
CONTROLS = {
    'entry': ('text', 'EIDOLITH playability check', False),
    'dialog': ('text', 'Start a temporary EIDOLITH check?', False),
    'cancel': ('text', 'Cancel', False),
    'approve': ('text', 'Start check', False),
    'end': ('text', 'End check and return to title', False),
    'world': ('content-desc', 'Vesperwake world.', True),
    'temporary': ('text', 'Temporary world', True),
}

def resolve(xml, selector):
    attribute, wanted, prefix = CONTROLS[selector]
    root = ET.fromstring(xml)
    points = []
    for node in root.iter('node'):
        if node.get('package') != PACKAGE or node.get('enabled') != 'true':
            continue
        value = node.get(attribute, '')
        if not (value.startswith(wanted) if prefix else value == wanted):
            continue
        m = re.fullmatch(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', node.get('bounds',''))
        if not m:
            raise ValueError('invalid candidate affordance bounds')
        a,b,c,d = map(int,m.groups())
        if not (a < c <= 8192 and b < d <= 8192):
            raise ValueError('offscreen or empty candidate affordance')
        points.append(((a+c)//2,(b+d)//2))
    if len(points) > 1:
        raise ValueError('ambiguous candidate affordance')
    return points[0] if points else None

def main():
    p=argparse.ArgumentParser()
    p.add_argument('xml')
    p.add_argument('selector', choices=tuple(CONTROLS))
    args=p.parse_args()
    try:
        with open(args.xml, 'rb') as f:
            xml=f.read(2*1024*1024+1)
        if len(xml)>2*1024*1024: return 2
        point=resolve(xml,args.selector)
    except (OSError,ET.ParseError,ValueError):
        return 2
    if not point: return 1
    print(*point)
    return 0

if __name__=='__main__':
    raise SystemExit(main())
