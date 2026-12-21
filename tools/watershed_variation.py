"""Measure Tiny pairs from watershed_survey output. No image input or seed edits."""
from collections import Counter
import csv
from itertools import combinations, groupby
from pathlib import Path
import sys

import numpy as np

HABITATS = ("AstralFrontier Cloudgardens ZephyrIsles EmpyreanCities Thunderwreath "
            "AuroralSea Dreadtide Lanternfen VitrialSteppe Sunscar Rimepeak Windgrass "
            "Cloudpine Rootlands Sporewood CrystalVault HollowDeeps BuriedAges AbyssalCrust Infernum").split()
OPENING = ("Spawn", "AqueductSpan", "EarlyDiscovery", "DescentMouth")
SITES = OPENING + ("Ruin1", "Ruin2", "Ruin3")
WIDTH, HEIGHT = 1024, 512


def connectivity(mask, surface):
    # Four-neighbour components of collision-empty tiles strictly under the local
    # datum. Water is passable here. We do not count jump- or tool-reachability.
    space = mask & (np.arange(HEIGHT)[:, None] > surface)
    prev = []
    parents, area, mouth = [], [], []

    def root(i):
        while parents[i] != i:
            parents[i] = parents[parents[i]]
            i = parents[i]
        return i

    for y, row in enumerate(space):
        spans = np.flatnonzero(np.diff(np.r_[False, row, False])).reshape(-1, 2)
        curr = []
        j = 0
        for a, b in spans:
            n = len(area)
            parents.append(n)
            area.append(int(b-a))
            mouth.append(bool(np.any(mask[y-1, a:b] & ~space[y-1, a:b])
                              or (a and mask[y, a-1] and not row[a-1])
                              or (b < WIDTH and mask[y, b] and not row[b])))
            while j < len(prev) and prev[j][1] <= a:
                j += 1
            k = j
            while k < len(prev) and prev[k][0] < b:
                r = root(prev[k][2])
                if r != n:
                    parents[r] = n
                    area[n] += area[r]
                    mouth[n] |= mouth[r]
                k += 1
            curr.append((a, b, n))
        prev = curr
    roots = [i for i in range(len(area)) if i == parents[i]]
    return dict(voids=int(space.sum()), components=len(roots),
                largest=max((area[i] for i in roots), default=0),
                sealed_8=sum(not mouth[i] and area[i] >= 8 for i in roots),
                daylight_cells=sum(area[i] for i in roots if mouth[i]))


def alignment(a, b, names=SITES, normalized=False):
    # Score a named locus at most once. Missing landmarks lower the score.
    # Optimize reflection and translation exactly for rectangular tolerances
    # using the lower interval endpoints of each difference as candidates.
    keys = [k for k in names if k in a and k in b]
    union = sum(k in a or k in b for k in names)
    p, q = [np.array([s[k] for k in keys], dtype=float) for s in (a, b)]
    tol = np.array([4., 3.])
    if normalized:
        p, q = [v / np.maximum(np.ptp(v, axis=0), 1.) for v in (p, q)]
        tol = np.array([.06, .10])
    best = (0, 0, 0)
    for flip in (1, -1):
        diff = p - q * [flip, 1]
        dx, dy = (np.abs(diff[:, None, :] - (diff[None, :, :] - tol)) <= tol+1e-8).transpose(2, 0, 1)
        scores = dx.T.astype(int) @ dy
        best = max(best, (int(scores.max()), flip, len(keys)))
    return round(best[0]/union, 4), best[1]


def world(folder, seed, rev):
    base = folder / f"{seed}-{rev}"
    sites = {k: (int(x), int(y)) for k, x, y in
             (s.split() for s in base.with_suffix(".txt").read_text().splitlines())}
    raw = np.fromfile(base.with_suffix(".raw"), np.uint8).reshape(HEIGHT, WIDTH, 3)
    x, surface, flint = np.loadtxt(base.with_suffix(".surface"), dtype=int).T
    assert np.array_equal(x, np.arange(-512, 512))
    sx, sy = sites["Spawn"]
    habitats = raw[surface, np.arange(WIDTH), 0]
    runs = [HABITATS[h] for h, _ in groupby(habitats)]
    adj = set("/".join(sorted(z)) for z in zip(runs, runs[1:]))
    triples = set("/".join(min(z, z[::-1])) for z in zip(runs, runs[1:], runs[2:]))
    row = dict(revision=rev, seed=seed, size="Tiny", spawn_x=sx, spawn_y=sy,
               habitat=HABITATS[habitats[sx+512]], west=runs[0], east=runs[-1],
               span_count=len(runs), edges=len(adj), repeats=len(runs)-len(set(runs)),
               ruins=sum(k.startswith("Ruin") for k in sites), relief=int(np.ptp(surface)),
               exposed_flint_columns=int((flint>=0).sum()))
    dist = np.where(flint>=0, abs(x-sx)+abs(flint-sy), 10000)
    if dist.min() < 10000:
        row["nearest_flint_dx_dy"] = "|".join(f"{x[i]-sx},{flint[i]-sy}" for i in np.flatnonzero(dist == dist.min()))
    for k in SITES[1:]:
        if k in sites:
            row[k+"_dx"] = sites[k][0]-sx
            row[k+"_dy"] = sites[k][1]-sy
    row.update(connectivity(raw[:, :, 2] == 0, surface))
    row["habitat_runs"] = "/".join(runs)
    row["adjacencies"] = " ".join(sorted(adj))
    return row, sites, triples


def write(path, rows):
    with path.open("w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(dict.fromkeys(k for d in rows for k in d)))
        w.writeheader()
        w.writerows(rows)


def run(folder, dest):
    seeds = list(map(int, (Path(__file__).resolve().parents[1]/"tests/watershed-cohort.txt").read_text().split()))
    all_worlds, pairs = [], []
    for rev in (2, 3):
        worlds = [world(folder, seed, rev) for seed in seeds]
        all_worlds.extend(w[0] for w in worlds)
        results = []
        for (ra, a, ta), (rb, b, tb) in combinations(worlds, 2):
            fraction, flip = alignment(a, b)
            results.append(dict(revision=rev, a=ra["seed"], b=rb["seed"], overlap=fraction,
                                mirrored=flip<0, normalized=alignment(a, b, normalized=True)[0],
                                opening=alignment(a, b, names=OPENING)[0],
                                same_start=ra["habitat"]==rb["habitat"],
                                shared_triples=len(ta & tb), union_triples=len(ta | tb)))
        pairs.extend(results)
        print(rev, Counter(w[0]["habitat"] for w in worlds))
        for k in ("overlap", "normalized", "opening"):
            print(k, "mean", round(np.mean([p[k] for p in results]), 3),
                  "at least 75%", sum(p[k]>=.75 for p in results), "of", len(results))
        print("closest", max(results, key=lambda p:p["overlap"]))
    write(dest/"Watershed-worlds.csv", all_worlds)
    write(dest/"Watershed-pairs.csv", pairs)
    # Neither recolouring nor substrate noise changes a site's identity or coordinates.
    # The detector consumes positions only. Apply the controls to every layout.
    controls = []
    for w in worlds:
        a = w[1]
        for name, other in (
            ("palette", a.copy()), ("new_noise_same_sites", a.copy()),
            ("mirror_shift", {k:(32-x,y+7) for k,(x,y) in a.items()}),
            ("jitter", {k:(x+i%3-1,y-i%3+1) for i,(k,(x,y)) in enumerate(a.items())}),
            ("scale", {k:(3*x-77,2*y+5) for k,(x,y) in a.items()})):
            score = alignment(a, other, normalized=name=="scale")[0]
            assert score==1, (name, score)
            controls.append(dict(seed=w[0]["seed"], transform=name, overlap=score))
    write(dest/"Watershed-controls.csv", controls)


if __name__ == "__main__":
    run(Path(sys.argv[1]), Path(sys.argv[2]))
