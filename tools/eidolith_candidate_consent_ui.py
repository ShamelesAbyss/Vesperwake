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
    'copy': ('text', 'Copy trial receipt', False),
    'copy_disabled': ('text', 'Copy trial receipt', False),
    'copied': ('text', 'Trial receipt copied', False),
    'world': ('content-desc', 'Vesperwake world.', True),
    'temporary': ('text', 'Temporary world', True),
}

def belongs(node):
    return (node.get('package') == PACKAGE and node.get('enabled') == 'true' and
            node.get('visible-to-user', 'true') == 'true')


def position(node):
    m = re.fullmatch(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', node.get('bounds',''))
    if not m:
        raise ValueError('invalid candidate affordance bounds')
    a,b,c,d = map(int,m.groups())
    if not (a < c <= 8192 and b < d <= 8192):
        raise ValueError('offscreen or empty candidate affordance')
    return (a+c)//2,(b+d)//2


def singleton(nodes):
    if len(nodes) > 1:
        raise ValueError('ambiguous candidate affordance')
    return nodes[0] if nodes else None


def alert_choice(root, selector):
    # Android platform AlertDialog can transform its text to upper case. Never
    # click on a string alone: require the visible expected title and both exact
    # platform button IDs and labels in its own alert parent panel.
    title = singleton([node for node in root.iter('node')
                       if belongs(node) and node.get('text') == CONTROLS['dialog'][1]])
    if title is None:
        return None
    position(title)
    parents = {child: parent for parent in root.iter() for child in parent}
    panel = parents.get(title)
    while panel is not None and panel.get('resource-id') != 'android:id/parentPanel':
        panel = parents.get(panel)
    if panel is None or panel.get('package') != PACKAGE:
        return None
    choices = {}
    for name, expected in (('cancel', 'android:id/button2'), ('approve', 'android:id/button1')):
        candidates = [node for node in panel.iter('node') if belongs(node) and
                      node.get('resource-id') == expected]
        node = singleton(candidates)
        if (node is None or node.get('clickable') != 'true' or
                node.get('text', '').casefold() != CONTROLS[name][1].casefold()):
            return None
        choices[name] = position(node)
    if choices['cancel'] == choices['approve']:
        raise ValueError('overlapping alert choices')
    return choices[selector]


def resolve(xml, selector):
    root = ET.fromstring(xml)
    if selector in ('cancel', 'approve'):
        return alert_choice(root, selector)
    attribute, wanted, prefix = CONTROLS[selector]
    nodes = []
    for node in root.iter('node'):
        if selector == 'copy_disabled':
            if (node.get('package') != PACKAGE or node.get('enabled') != 'false' or
                    node.get('visible-to-user', 'true') != 'true'):
                continue
        elif not belongs(node):
            continue
        if selector in ('copy','copied') and node.get('clickable') != 'true':
            continue
        value = node.get(attribute, '')
        if value.startswith(wanted) if prefix else value == wanted:
            nodes.append(node)
    choice = singleton(nodes)
    return position(choice) if choice is not None else None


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
