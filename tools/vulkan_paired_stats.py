#!/usr/bin/env python3
"""Summarize complete controlled lavapipe trial rows. Never GPU timing."""
from collections import defaultdict
import argparse
import csv
import math
import statistics
from pathlib import Path

COLS=['round','order','mode','enqueue_ns','submit_to_fence_ns']
MODES=('four queue calls / four commands','one queue call / four commands','one queue call / four-layer command')

def summary(rows):
    return [round(statistics.median(rows)/1000,3),
            round(sorted(rows)[math.ceil(.95*len(rows))-1]/1000,3)]

def load(source):
    a=defaultdict(dict)
    with source.open(newline='') as f:
        reader=csv.DictReader(f)
        if reader.fieldnames!=COLS:
            raise ValueError('invalid CSV header')
        for row in reader:
            if set(row)!=set(COLS):
                raise ValueError('invalid row')
            rep,order,mode,enqueue,total=[int(row[key]) for key in COLS]
            if not(0<=rep<180 and 0<=mode<3 and 0<=order<3 and 0<enqueue<=total and mode not in a[rep]):
                raise ValueError('invalid or duplicate sample')
            a[rep][mode]=order,enqueue,total
    if set(a)!=set(range(180)) or any(set(rows)!=set(range(3)) or {r[0] for r in rows.values()}!=set(range(3)) for rows in a.values()):
        raise ValueError('missing/duplicated round order')
    a=[a[i] for i in range(180)]
    permutations={tuple(b[mode][0] for mode in range(3)) for b in a}
    if len(permutations)!=6 or any(sum(tuple(b[mode][0] for mode in range(3))==p for b in a)!=30 for p in permutations):
        raise ValueError('unbalanced six-permutation order')
    return a

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('logs',nargs='+',type=Path)
    args=p.parse_args()
    for f in args.logs:
        rows=load(f)
        print(f'{f.name}: p50 and p95 in microseconds; 180 paired rounds')
        for m,name in enumerate(MODES):
            rank=[r[m] for r in rows]
            print(f'  {name}: enqueue {summary([r[1] for r in rank])}; completion {summary([r[2] for r in rank])}')
if __name__=='__main__':
    main()
