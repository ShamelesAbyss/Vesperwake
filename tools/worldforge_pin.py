# SPDX-License-Identifier: Apache-2.0
"""Check byte-exact upstream modules offline or stage a reviewed engine bump.

Verify with no arguments. To refresh, pass --source <local read-only git
checkout> --pin <reviewed 40-digit revision> on an isolated game branch.
Only the two listed modules, their tests and the license may be written.
"""
import argparse
from hashlib import sha256
from pathlib import Path
import json
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]
LOCK = ROOT / "engine/worldforge-vii.json"
BASE = "engine/eidolith/"
MODULES = ("cosmogenesis", "overdrive")
NAMES = {BASE + "src/worldforge/" + n + ".rs" for n in MODULES}
NAMES.update(BASE + "tests/" + n + ".rs" for n in
             ("cosmogenesis_core", "cosmogenesis_qualification", "overdrive_core"))
LICENSE = BASE + "WORLD_FORGE_LICENSE"
PATH = re.compile(BASE + r"src/worldforge/(?:cosmogenesis|overdrive)/[a-z_]+\.rs")


def check(ok, message):
    if not ok:
        raise SystemExit(message)


def verify(record):
    check(set(record["files"]) >= NAMES | {LICENSE}, "missing modules")
    for name, digest in record["files"].items():
        check(name == LICENSE or name in NAMES or PATH.fullmatch(name), name)
        p = ROOT / name
        check(p.resolve() == p and sha256(p.read_bytes()).hexdigest() == digest, name)


def adaptations(files):
    """Exact, reviewed substitutions. An upstream change requires a new review."""
    changed = {}
    def edit(module, old, new, count=1):
        path = BASE + "src/worldforge/cosmogenesis/" + module + ".rs"
        changed.setdefault(path, sha256(files[path]).hexdigest())
        check(files[path].count(old.encode()) == count, "review adaptation in " + path)
        files[path] = files[path].replace(old.encode(), new.encode())

    edit("pipeline", "(u64::from(spec.id) * 0x9E37_79B9_7F4A_7C15)",
         "u64::from(spec.id).wrapping_mul(0x9E37_79B9_7F4A_7C15)")
    edit("pipeline", "let band = match strata_coord", "match strata_coord")
    edit("pipeline", "    };\n    band\n}", "    }\n}")
    edit("biosphere", "(ch.target_x - ch.cue_x).abs() as u32 + (ch.target_y - ch.cue_y).abs() as u32",
         "ch.target_x.abs_diff(ch.cue_x).saturating_add(ch.target_y.abs_diff(ch.cue_y))")
    edit("eval", "let palette_flagged = base_elev == base_elev; // Physical diff == 0!",
         """let mut recolored = reference.clone();
    for region in &mut recolored.regions {
        region.moisture = 4096 - region.moisture;
    }
    let palette_flagged = (-64..64).map(|i| recolored.surface_y(i * 4)).eq(base_elev.iter().copied());""")
    edit("plan", "for ri in 0..(regions.len().saturating_sub(1)).min(MAX_TUNNELS) {",
         "for (ri, region) in regions.iter().take(regions.len().saturating_sub(1).min(MAX_TUNNELS)).enumerate() {")
    edit("plan", "regions[ri].x_end", "region.x_end", 2)
    edit("plan", "regions[ri].void_mechanism", "region.void_mechanism")
    edit("plan", "regions[ri].subsurface_habitat.wall_matter()", "region.subsurface_habitat.wall_matter()")
    edit("plan", """self.coast.west_is_steep_cliff && (x - self.coast.west_reach_x).abs() < 12 {
            -6
        } else if self.coast.east_is_steep_cliff && (x - self.coast.east_reach_x).abs() < 12 {""",
         """(self.coast.west_is_steep_cliff && x.abs_diff(self.coast.west_reach_x) < 12)
            || (self.coast.east_is_steep_cliff && x.abs_diff(self.coast.east_reach_x) < 12) {""")
    return [dict(path=p, source_sha256=h) for p,h in changed.items()]


def stage(source, pin, old):
    check(re.fullmatch("[0-9a-f]{40}", pin), "require a full SHA")
    def git(*args):
        return subprocess.check_output(["git", "-c", "safe.directory=" + source.as_posix(),
                                        "-C", str(source), *args])
    git("merge-base", "--is-ancestor", "16680599fc2a2ba5d548c7d02d236edd7c7c2aae", pin)
    paths = set(git("ls-tree", "-r", "--name-only", pin).decode().splitlines())
    names = NAMES | {p for p in paths if PATH.fullmatch(p)} | {LICENSE}
    check(not set(old) - names, "review upstream removals manually")
    files = {}
    for name in sorted(names):
        p = ROOT / name
        check(p.resolve() == p and (not p.exists() or name in old), "would replace " + name)
        files[name] = git("show", pin + ":" + ("LICENSE" if name == LICENSE else name))
    record = dict(repository="https://github.com/ShamelesAbyss/EIDOLITH", commit=pin,
                  license="Apache-2.0", patches=adaptations(files), features=["worldforge::cosmogenesis", "worldforge::overdrive"],
                  files={n: sha256(b).hexdigest() for n, b in files.items()})
    for name, data in files.items():
        path = ROOT / name
        path.parent.mkdir(exist_ok=True, parents=True)
        path.write_bytes(data)
    LOCK.write_bytes((json.dumps(record, indent=2) + "\n").encode())
    return record


if __name__ == "__main__":
    a = argparse.ArgumentParser(description=__doc__)
    a.add_argument("--source", type=Path)
    a.add_argument("--pin")
    args = a.parse_args()
    record = None
    if LOCK.exists():
        record = json.loads(LOCK.read_bytes())
        verify(record)
    if args.source or args.pin:
        check(args.source and args.pin, "require both source and pin")
        record = stage(args.source.resolve(), args.pin, record["files"] if record else {})
    check(record, "missing dependency manifest")
    verify(record)
    print("WORLD_FORGE_SOURCE_PASS", record["commit"], len(record["files"]))
