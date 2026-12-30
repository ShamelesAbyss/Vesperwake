# SPDX-License-Identifier: Apache-2.0
"""Check byte-exact upstream modules offline or stage a reviewed engine bump.

Verify with no arguments. To refresh, pass --source <local read-only git
checkout> --pin <reviewed 40-digit revision> on an isolated game branch.
Only the listed 2D modules, offline art crate, tests and license may be written.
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
NAMES.update(BASE + n for n in [
    "src/boss_engine.rs",
    "src/combat.rs",
    "src/content_pack.rs",
    "src/ecosystem.rs",
    "src/kinetic_bodies.rs",
    "src/kinetics_v2.rs",
    "src/living_terrain.rs",
    "src/lumen_atmosphere.rs",
    "src/lumen_v2.rs",
    "src/parallel.rs",
    "src/projectiles.rs",
    "src/resonance_acoustics.rs",
    "src/worldforge/discovery.rs",
    "src/worldforge/population.rs",
    "src/worldforge/render_snapshot.rs",
    "src/worldforge/terrain.rs",
    "src/worldforge/terrain/character.rs",
    "tests/boss_engine.rs",
    "tests/combat.rs",
    "tests/content_pack.rs",
    "tests/ecosystem.rs",
    "tests/kinetic_bodies.rs",
    "tests/kinetics_v2.rs",
    "tests/living_terrain.rs",
    "tests/lumen_atmosphere.rs",
    "tests/lumen_v2.rs",
    "tests/projectiles.rs",
    "tests/resonance_acoustics.rs",
    "tests/worldforge.rs",
    "tests/worldforge_character.rs",
    "tests/worldforge_discovery.rs",
    "tests/worldforge_population.rs",
    "tests/worldforge_qualification.rs",
    "tests/worldforge_region_store.rs",
    "tests/worldforge_render_snapshot.rs",
    "tests/worldforge_scheduling.rs",
    "tests/worldforge_terrain.rs"
])
NOOSPHERE = (
    "agent_budget", "biosphere_v2", "cortex", "hereditas", "hyperion",
    "mnemosyne", "noosphere_checkpoint", "noosphere_learning",
    "noosphere_neural", "noosphere_telemetry", "synapse",
)
NAMES.update(BASE + "src/" + name + ".rs" for name in NOOSPHERE)
NAMES.update(BASE + name for name in (
    "src/cataclysm/frontier/resident.rs",
    "tests/noosphere_integrated.rs",
    "tests/noosphere_learning_replay.rs",
    "tests/noosphere_slice.rs",
))
AION = (
    "aegis_governor", "atlas", "chronos", "entropy", "genesis_alife",
    "lumen_aion", "nexus", "oracle",
)
AION_TESTS = ("aegis", "atlas", "chronos", "entropy", "genesis", "lumen",
              "nexus", "oracle", "system_wide")
NAMES.update(BASE + "src/" + name + ".rs" for name in AION)
NAMES.update(BASE + "tests/aion_" + name + ".rs" for name in AION_TESTS)
LICENSE = BASE + "WORLD_FORGE_LICENSE"

# Offline art tools only. The Android FFI crate never depends on this crate.
PROMETHEUS = "6851ad796e3737eb67159230f6e91e65a071a9bf"
ART = "engine/eidolith-prometheus/"
ART_FILES = {ART + name for name in (
    "Cargo.lock",
    "Cargo.toml",
    "examples/demo_a_first_forest.rs",
    "examples/demo_b_first_creature.rs",
    "examples/demo_c_material_library.rs",
    "examples/demo_d_living_diorama.rs",
    "examples/demo_e_reconstruction_test.rs",
    "src/anima.rs",
    "src/argus.rs",
    "src/chroma.rs",
    "src/daedalus.rs",
    "src/flora.rs",
    "src/iconograph.rs",
    "src/lib.rs",
    "src/math.rs",
    "src/morphos.rs",
    "src/png.rs",
    "src/sonora.rs",
    "tests/prometheus_core.rs",
)}
NAMES.update(ART_FILES)
PATH = re.compile(BASE + r"src/worldforge/(?:cosmogenesis|overdrive)/[a-z_]+\.rs")


def check(ok, message):
    if not ok:
        raise SystemExit(message)


def verify(record, require_all=True):
    if require_all:
        check(record["commit"] == PROMETHEUS, "unexpected engine revision")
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

    edit("pipeline", "(u64::from(spec.id).wrapping_mul(0x9E37_79B9_7F4A_7C15))",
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
    edit("pipeline", 'pub fn sample_cosmo_matter(plan: &WorldPlan, x: i32, y: i32) -> CosmoMatter {', 'pub fn sample_cosmo_matter(plan: &WorldPlan, x: i32, y: i32) -> CosmoMatter {\n    sample_pinned_matter(plan,x,y,true)\n}\n\n/// Pre-Infinitum saves pin the original thermal ceiling.\npub(crate) fn sample_pinned_matter(plan: &WorldPlan, x: i32, y: i32, infinitum: bool) -> CosmoMatter {')
    edit("pipeline", 'let furnace_ceiling = (plan.height * 3 / 4) + thermal_wave;', 'let furnace_ceiling = plan.height * 3 / 4 + if infinitum { thermal_wave } else { 0 };')
    for name, old, new in [
        ('src/resonance_acoustics.rs', '0xA11CE_5EED_0001', '0x000A_11CE_5EED_0001'),
        ('src/worldforge/discovery.rs', "fn edit_lookup<'a, W: TileWorld>(\n    world: &'a W,", 'fn edit_lookup<W: TileWorld>(\n    world: &W,'),
        ('src/worldforge/discovery.rs', '    let mut best_cost: BTreeMap<((i32, i32), Vec<((i32, i32), u8)>), u32>', '    type SearchKey = ((i32, i32), Vec<((i32, i32), u8)>);\n    let mut best_cost: BTreeMap<SearchKey, u32>'),
        ('src/worldforge/discovery.rs', 'pub fn evaluate_opportunity<W, P, I>(', '#[allow(clippy::too_many_arguments)] // Public v0.3.0 adapter signature.\npub fn evaluate_opportunity<W, P, I>('),
        ('src/worldforge/discovery.rs', '    if dx.abs() == 1 && dy < 0 {\n        if !body_fits(from.0, from.1 - 1, profile, &mut get) {\n            return false;\n        }\n    }', '    if (dx.abs() == 1 && dy < 0) && !body_fits(from.0, from.1 - 1, profile, &mut get) {\n        return false;\n    }'),
        ('src/worldforge/discovery.rs', '        if (x0, y0) != a && (x0, y0) != b {\n            if world.matter(x0, y0).is_some_and(is_blocking) {\n                return false;\n            }\n        }', '        if ((x0, y0) != a && (x0, y0) != b) && world.matter(x0, y0).is_some_and(is_blocking) {\n            return false;\n        }'),
        ('src/worldforge/discovery.rs', '            if opp.kind == OpportunityKind::VisibleClue || opp.kind.is_actionable() {\n                if seen_clues.insert(opp.anchor) && first_clue_cost.is_none() {\n                    *first_clue_cost = Some(total_cost);\n                }\n            }', '            if (opp.kind == OpportunityKind::VisibleClue || opp.kind.is_actionable()) && seen_clues.insert(opp.anchor) && first_clue_cost.is_none() {\n                *first_clue_cost = Some(total_cost);\n            }'),
    ]:
        path=BASE+name
        changed.setdefault(path, sha256(files[path]).hexdigest())
        check(files[path].count(old.encode())==1, "review adaptation in "+path)
        files[path]=files[path].replace(old.encode(), new.encode())
    # A partially constructed thread pool must not strand a waiting
    # worker if Android refuses a later spawn. Use the existing Drop path,
    # with no changes to dispatch, queue semantics or successful results.
    path = BASE + "src/hyperion.rs"
    changed[path] = sha256(files[path]).hexdigest()
    for old, new in [
        ("let mut handles = Vec::with_capacity(if workers > 1 { workers } else { 0 });",
         """let mut pool = Self {
            workers,
            state,
            handles: Vec::with_capacity(if workers > 1 { workers } else { 0 }),
            submitted_jobs: 0,
            rejected_jobs: 0,
        };"""),
        ("let st = Arc::clone(&state);", "let st = Arc::clone(&pool.state);"),
        ("handles.push(h);", "pool.handles.push(h);"),
        ("""Ok(Self {
            workers,
            state,
            handles,
            submitted_jobs: 0,
            rejected_jobs: 0,
        })""", "Ok(pool)"),
        ("let mut fresh = Vec::with_capacity(self.workers);", "self.handles.reserve(self.workers);"),
        ("""                .map_err(|_| HyperionError::InvalidWorkerCount)?;
            fresh.push(h);
        }
        self.handles = fresh;""", """                .map_err(|_| {
                    self.stop_inner();
                    HyperionError::InvalidWorkerCount
                })?;
            self.handles.push(h);
        }"""),
    ]:
        check(files[path].count(old.encode()) == 1, "review worker ownership in " + path)
        files[path] = files[path].replace(old.encode(), new.encode())
    # Count ATLAS cancellations at the epoch barrier, regardless of worker timing.
    for name, old, new, count in [
        ('src/atlas.rs', '        let before_s = self.serial_queue.len();', '        // Pending keys cover queued, worker-owned and ready-but-unpublished jobs.\n        // Charge one cancellation per logical request, including an in-flight\n        // completion that the worker silently drops at the epoch barrier.\n        self.metrics.stale_jobs_rejected = self.metrics.stale_jobs_rejected\n            .saturating_add(self.pending_keys.len() as u64);', 1),
        ('src/atlas.rs', '        self.metrics.stale_jobs_rejected += (before_s - self.serial_queue.len()) as u64;\n', '', 1),
        ('src/atlas.rs', '                let before = g.queue.len();\n', '', 1),
        ('src/atlas.rs', '                self.metrics.stale_jobs_rejected += (before - g.queue.len()) as u64;', '                g.ready.retain(|r| r.epoch >= cur_epoch);', 1),
        ('src/atlas.rs', '                    self.metrics.stale_jobs_rejected += 1;\n', '', 2),
        ('tests/aion_atlas.rs', '    std::thread::sleep(Duration::from_millis(10));\n    let _ = atlas.poll(16);', '    let start = std::time::Instant::now();\n    while !atlas.is_resident(dest) && start.elapsed() < Duration::from_secs(5) {\n        atlas.poll(16);\n        std::thread::yield_now();\n    }', 1),
        ('tests/aion_atlas.rs', '    assert!(atlas.metrics.stale_jobs_rejected >= 1);', '    assert!(!atlas.is_resident(neg_key));\n    assert_eq!(atlas.metrics.stale_jobs_rejected, 1);', 1),
    ]:
        path = BASE + name
        changed.setdefault(path, sha256(files[path]).hexdigest())
        check(files[path].count(old.encode()) == count, "review ATLAS in " + path)
        files[path] = files[path].replace(old.encode(), new.encode())
    # Upstream fixtures intentionally set one parameter at a time.
    for fixture in ("entropy", "system_wide"):
        path = BASE + "tests/aion_" + fixture + ".rs"
        changed[path] = sha256(files[path]).hexdigest()
        files[path] = b"#![allow(clippy::field_reassign_with_default)]\n" + files[path]
    return [dict(path=p, source_sha256=h) for p,h in changed.items()]


def stage(source, pin, old):
    check(re.fullmatch("[0-9a-f]{40}", pin), "require a full SHA")
    def git(*args):
        return subprocess.check_output(["git", "--no-replace-objects", "--no-lazy-fetch",
                                        "-c", "safe.directory=" + source.as_posix(),
                                        "-C", str(source), *args])
    git("merge-base", "--is-ancestor", "16680599fc2a2ba5d548c7d02d236edd7c7c2aae", pin)
    git("merge-base", "--is-ancestor", "8be5e885e94770352b965be508c9e097e6425de0", pin)
    git("merge-base", "--is-ancestor", "2fd856309ec4ab59da8cbd4d62896404790d1c62", pin)
    check(pin == PROMETHEUS, "review a new revision before importing")
    paths = set(git("ls-tree", "-r", "--name-only", pin).decode().splitlines())
    check({p for p in paths if p.startswith(ART)} == ART_FILES, "unexpected art crate files")
    names = NAMES | {p for p in paths if PATH.fullmatch(p)} | {LICENSE}
    check(not set(old) - names, "review upstream removals manually")
    files = {}
    for name in sorted(names):
        p = ROOT / name
        check(p.resolve() == p and (not p.exists() or name in old), "would replace " + name)
        files[name] = git("show", pin + ":" + ("LICENSE" if name == LICENSE else name))
    record = dict(repository="https://github.com/ShamelesAbyss/EIDOLITH", commit=pin,
                  license="Apache-2.0", patches=adaptations(files),
                  features=[
                      "worldforge::cosmogenesis",
                      "worldforge::overdrive",
                      "kinetics_v2",
                      "projectiles",
                      "combat",
                      "ecosystem",
                      "boss_engine",
                      "living_terrain",
                      "lumen_v2",
                      "parallel",
                      *NOOSPHERE,
                      *AION,
                      "cataclysm::frontier::resident",
                  ],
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
        verify(record, require_all=not (args.source or args.pin))
    if args.source or args.pin:
        check(args.source and args.pin, "require both source and pin")
        record = stage(args.source.resolve(), args.pin, record["files"] if record else {})
    check(record, "missing dependency manifest")
    verify(record)
    print("WORLD_FORGE_SOURCE_PASS", record["commit"], len(record["files"]))
