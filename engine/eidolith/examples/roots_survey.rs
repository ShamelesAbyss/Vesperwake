//! Developer-only Continental placement audit. Run with --release and an
//! output directory followed by terrain profile (1, 2 or 3, default 1). Optional third argument "starts" skips slabs.
//!
//! A fourth argument "hold" keeps the same axis pressed through a fall or
//! brief blocked tick, for the same 226 tick budget per leg. The default
//! reproduces the historical stop-on-first-block script. "jump" additionally
//! taps jump after a grounded collision. No warps, kit grants or retries.
//! "Starts" settle via ordinary simulation. On a detached clone use actual
//! field commands, walk along the guide without jumps, cut, gather, return
//! and attempt one sale. A miss does not prove the area is inaccessible.
//! Regions are fixed survey windows:
//! place an observer over every candidate floor to ask the production Rust
//! packet for a root. This is neither a walk nor proof of rendered pixels.
//! Heights in reports are local. Add y_offset to get absolute WorldForge y.
use eidolith::{
    genesis::{Matter, Size},
    vesper_world::VesperWorld,
    worldforge::{terrain::TerrainProfile, WorldKey},
};
use std::{
    env,
    fs::File,
    io::{BufWriter, Write},
    path::PathBuf,
};
const SPECIES: [&str; 20] = [
    "Orbit arbor",
    "Mist pear",
    "Sail cedar",
    "Belfry plane",
    "Fork ash",
    "Tide mangrove",
    "Abyss fan",
    "Wickwillow",
    "Chime acacia",
    "Cistern tree",
    "Frost larch",
    "Banner poplar",
    "Moon fir",
    "Cathedral root",
    "Bellcap giant",
    "Glasswood",
    "Hush yew",
    "Archive fig",
    "Coalroot",
    "Cinder cypress",
];
const HABITATS: [&str; 20] = [
    "AstralFrontier",
    "Cloudgardens",
    "ZephyrIsles",
    "EmpyreanCities",
    "Thunderwreath",
    "AuroralSea",
    "Dreadtide",
    "Lanternfen",
    "VitrialSteppe",
    "Sunscar",
    "Rimepeak",
    "Windgrass",
    "Cloudpine",
    "Rootlands",
    "Sporewood",
    "CrystalVault",
    "HollowDeeps",
    "BuriedAges",
    "AbyssalCrust",
    "Infernum",
];
// Eight draws from OS entropy held out of the initial grove rules.
const HOLD: [i64; 8] = [
    6140118059123260434,
    -5848991759643691370,
    -4388508304438228747,
    5331042447747703535,
    217561133178424022,
    4170129068977646827,
    -8640277605752915394,
    -6576973820306126242,
];
// Independent signed OS entropy draws frozen after V2 approach priority.
const FRESH: [i64; 8] = [
    4293794244548126402,
    -3660219038427049668,
    656671374778162767,
    -5876037280527751500,
    2102149229531348457,
    -748051593445661186,
    -5159071337453151287,
    220758515999773748,
];
const WIDTH: usize = 32;
const HEADER:&str="habitat,species,regions,columns,solid,eligible,accepted,mature,ancient,direct_target,left_target,right_target,overlap,clusters,min_spacing,max_spacing,max_gap,repeat,site_overlap,ordered_packet_diff,water_anchors,empty_regions,full_clear_gap";
#[derive(Default, Clone, Copy)]
struct Stats {
    windows: u32,
    columns: u32,
    solid: u32,
    eligible: u32,
    accepted: u32,
    mature: u32,
    ancient: u32,
    direct: u32,
    left: u32,
    right: u32,
    overlap: u32,
    clusters: u32,
    min: u32,
    max: u32,
    gap: u32,
    repeat: u32,
    site: u32,
    diff: u32,
    wet: u32,
    empty: u32,
    clear_gap: u32,
}
fn low(a: u32, b: u32) -> u32 {
    if a == 0 || b == 0 {
        a.max(b)
    } else {
        a.min(b)
    }
}
impl Stats {
    fn add(&mut self, s: Self) {
        self.windows += 1;
        self.columns += s.columns;
        self.solid += s.solid;
        self.eligible += s.eligible;
        self.accepted += s.accepted;
        self.mature += s.mature;
        self.ancient += s.ancient;
        self.direct += s.direct;
        self.left += s.left;
        self.right += s.right;
        self.overlap += s.overlap;
        self.clusters += s.clusters;
        self.min = low(self.min, s.min);
        self.max = self.max.max(s.max);
        self.gap = self.gap.max(s.gap);
        self.repeat += s.repeat;
        self.site += s.site;
        self.diff += s.diff;
        self.wet += s.wet;
        self.empty += s.empty;
        self.clear_gap = self.clear_gap.max(s.clear_gap);
    }
    fn line(self, k: usize) -> String {
        let mut data = format!("{},{}", HABITATS[k], SPECIES[k]);
        for n in [
            self.windows,
            self.columns,
            self.solid,
            self.eligible,
            self.accepted,
            self.mature,
            self.ancient,
            self.direct,
            self.left,
            self.right,
            self.overlap,
            self.clusters,
            self.min,
            self.max,
            self.gap,
            self.repeat,
            self.site,
            self.diff,
            self.wet,
            self.empty,
            self.clear_gap,
        ] {
            data.push(',');
            data.push_str(&n.to_string());
        }
        data
    }
}
#[derive(Default, Clone, Copy)]
struct Band {
    stats: Stats,
    present: [bool; WIDTH],
    eligible: [bool; WIDTH],
    roots: [Option<(i32, i32, i32)>; WIDTH],
    first: Option<(i32, i32)>,
}
impl Band {
    // Spacing only between occupied columns of one contiguous habitat run.
    // Clusters have at least three columns linked by gaps of at most 5.
    // Repeats are consecutive equal spacings with repeated age and lean.
    fn summary(mut self) -> Stats {
        let s = &mut self.stats;
        let (mut gap, mut open, mut chain, mut last_step) = (0, 0, 0, 0);
        let mut prev = None;
        for i in 0..WIDTH {
            if !self.present[i] {
                prev = None;
                gap = 0;
                open = 0;
                chain = 0;
                last_step = 0;
                continue;
            }
            s.columns += 1;
            if let Some((age, lean, y)) = self.roots[i] {
                gap = 0;
                open = 0;
                chain += 1;
                if let Some((col, past_age, past_lean, past_y)) = prev {
                    let dx = i as u32 - col;
                    if dx > 5 {
                        chain = 1;
                    }
                    if dx == last_step && (age, lean) == (past_age, past_lean) {
                        s.repeat += 1;
                    }
                    if dx < 3 && y.abs_diff(past_y) < 4 {
                        s.overlap += 1;
                    }
                    last_step = dx;
                    s.min = low(s.min, dx);
                    s.max = s.max.max(dx);
                }
                if chain == 3 {
                    s.clusters += 1;
                }
                prev = Some((i as u32, age, lean, y));
            } else {
                gap += 1;
                open = if self.eligible[i] { open + 1 } else { 0 };
                s.gap = s.gap.max(gap);
                s.clear_gap = s.clear_gap.max(open);
            }
        }
        s.empty = u32::from(s.accepted == 0);
        s.windows = 1;
        *s
    }
}

fn settle(seed: i64, size: Size, profile: u16) -> VesperWorld {
    let mut w = VesperWorld::begin_continental_versioned(
        WorldKey {
            id: [11; 16],
            seed,
            size,
        },
        profile,
        1,
    )
    .unwrap();
    for _ in 0..12 {
        if w.is_grounded() {
            break;
        }
        w.step_tick(0., false);
    }
    w
}
fn field(w: &mut VesperWorld, page: i32, v: i32) -> bool {
    let p = w.roots_frame(page);
    p[3..7].contains(&v) && w.roots_use(w.world_session_id, p[1] as u32, v)
}
fn walk(w: &mut VesperWorld, dx: i32, hold: bool, vault: bool, effort: &mut [i64; 4]) -> (&'static str, i32, i32, i32) {
    let home = w.x;
    let mut jump = false;
    let start = w.clock_ticks;
    if !(120..=123).all(|v| field(w, 1, v)) {
        return ("kit", 0, 0, 0);
    }
    effort[0] = w.clock_ticks - start;
    for _ in 0..=225 {
        let p = w.roots_frame(1);
        if p[3..7].contains(&124) {
            let root = (p[15], p[16]);
            effort[1] = w.clock_ticks - start;
            for _ in 0..p[19] {
                if !field(w, 1, 124) {
                    return ("bite", root.0, root.1, 0);
                }
                for _ in 0..12 {
                    w.step_tick(0., false);
                }
            }
            for _ in 0..8 {
                w.step_tick(0., false);
            }
            if !field(w, 1, 125) {
                return ("logs", root.0, root.1, 0);
            }
            let timber = w.roots.timber;
            jump = false;
            effort[2] = w.clock_ticks - start;
            for _ in 0..=225 {
                if field(w, 3, 163) {
                    effort[3] = w.clock_ticks - start;
                    return ("sold", root.0, root.1, timber);
                }
                let axis = (home - w.x).signum();
                if (home - w.x).abs() < 0.1 {
                    break;
                }
                let last = w.x;
                w.step_tick(axis, jump);
                jump = vault && !jump && last == w.x && w.is_grounded();
                if last == w.x && !hold {
                    break;
                }
            }
            return ("return", root.0, root.1, timber);
        }
        if dx == 0 {
            return ("bearing", 0, 0, 0);
        }
        let last = w.x;
        w.step_tick(dx.signum().into(), jump);
        jump = vault && !jump && last == w.x && w.is_grounded();
        if (last == w.x && !hold) || (home - w.x).abs() > dx.abs() as f64 + 0.1 {
            break;
        }
    }
    ("walk", 0, 0, 0)
}
fn observer(w: &mut VesperWorld, x: i32, y: i32) {
    w.x = x as f64 + 0.5;
    w.y = y as f64 - 0.72;
    w.vy = 0.;
}
fn targets(w: &mut VesperWorld, x: i32, y: i32, dx: i32) -> bool {
    for rise in [0, -1, 1] {
        observer(w, x + dx, y + rise);
        if w.blocked(w.x, w.y) || !w.is_grounded() {
            continue;
        }
        let mut p = [0; 28];
        w.grove_frame(&mut p);
        if p[17] > 0 && p[15] == x && p[16] == y {
            return true;
        }
    }
    false
}
// A zone is a WorldPlan label, not a habitat, solid or rendered backdrop.
// Count physical samples and TRL1 producer admissions separately. The
// probe stance is the same grounded, four-open-cell ledge as the tree scan.
#[derive(Default, Clone, Copy)]
struct Zone {
    cells: u32,
    air: u32,
    water: u32,
    sand: u32,
    stone: u32,
    eligible: u32,
    packet: u32,
    trees: u32,
    first: Option<(i32, i32)>,
}
fn scan(w: &mut VesperWorld, left: i32, top: Option<i32>, offset: i32) -> ([Band; 20], [Zone; 4]) {
    // Validate against independent GENESIS sampling and substrate, not the
    // species in the published packet. An exposed tip stays in its band.
    // Only wide V2 shelves borrow the wind belt below. V3 uses its own
    // regional shelf climate from continental_cell. Zone counts still
    // describe the underlying rock, even when a crown differs from it.
    let key = w.continental_key().unwrap();
    let world_height = key.size.dimensions().1;
    let sky = eidolith::wild::identity(key).world;
    let mut bands = [Band::default(); 20];
    let mut zones = [Zone::default(); 4];
    let sites = w.ruins().unwrap().0;
    for i in 0..WIDTH {
        let x = left + i as i32;
        let surface = w.surface(x);
        let start = top.unwrap_or(surface);
        let height = if top.is_some() { 32 } else { 1 };
        let mut clear = 0;
        for y in start - 4..start + height {
            let cell = w.continental_cell(x, y).unwrap();
            let absolute = y + offset;
            let k = if w.terrain_version() != 3 && y < surface - 8 && absolute < world_height / 4 {
                let shelf = w.terrain_version() == 2
                    && absolute < world_height / 8
                    && !matches!(cell.matter, Matter::Air | Matter::Water)
                    && (x - 2..=x + 2)
                        .all(|c| matches!(w.natural(c, y + 1), 1..=3) && w.natural(c, y - 2) == 0);
                let band = if shelf { world_height / 6 } else { absolute };
                sky.cell(x, band).unwrap().habitat as usize
            } else {
                cell.habitat as usize
            };
            let band = &mut bands[k];
            let zone_id = w.deep_cell_meta(x, y).biome as usize;
            let z = &mut zones[zone_id];
            if y >= start {
                band.present[i] = true;
                z.cells += 1;
                z.air += u32::from(cell.matter == Matter::Air);
                z.water += u32::from(cell.matter == Matter::Water);
                z.sand += u32::from(cell.matter == Matter::Sand);
                z.stone += u32::from(cell.matter == Matter::Stone);
            }
            if matches!(cell.matter, Matter::Air | Matter::Water) {
                clear += 1;
                continue;
            }
            let space = clear;
            clear = 0;
            if y < start {
                continue;
            }
            let s = &mut band.stats;
            s.solid += 1;
            if space < 4 || !matches!(w.tile(x, y), 1..=3) {
                continue;
            }
            band.eligible[i] = true;
            s.eligible += 1;
            observer(w, x, y);
            z.eligible += 1;
            if zone_id != 0 && !w.blocked(w.x, w.y) && w.is_grounded() {
                let field = w.field_frame();
                let n = zone_id as i32;
                if field[10] == 20 + n && field[25] == n && field[26] == n {
                    z.packet += 1;
                    z.first.get_or_insert((x, y));
                }
            }
            let f = w.trees_frame(0);
            if f[2] == 0 || f[0] != x || f[1] != y {
                continue;
            }
            assert_eq!(f[3], k as i32 + 1, "species at {x} {y}");
            s.accepted += 1;
            z.trees += 1;
            s.mature += u32::from(f[2] == 2);
            s.ancient += u32::from(f[2] == 3);
            s.wet += u32::from(w.continental_cell(x, y - 1).unwrap().matter == Matter::Water);
            s.site += u32::from(
                w.world_plan()
                    .is_some_and(|p| p.reservation_at(x, y + p.y_offset).is_some())
                    || sites.iter().flatten().any(|r| {
                        r.x.abs_diff(x) <= 1
                            && (r.y.min(r.seat) - 2..=r.y.max(r.seat) + 2).contains(&y)
                    }),
            );
            s.direct += u32::from(targets(w, x, y, 0));
            s.left += u32::from(targets(w, x, y, -1));
            s.right += u32::from(targets(w, x, y, 1));
            // Ask the same root as the last item of an offset page from
            // another observer x, with identical height and world state.
            observer(w, x + 1, y);
            if w.trees_frame(-4)[21..] != f[..7] {
                s.diff += 1;
            }
            band.first.get_or_insert((x, y));
            band.roots[i].get_or_insert((f[2], f[5], y));
        }
    }
    (bands, zones)
}

fn main() -> std::io::Result<()> {
    let folder = PathBuf::from(env::args_os().nth(1).expect("output directory"));
    let profile = match env::args().nth(2).as_deref() {
        None | Some("1") => 1,
        Some("2") => 2,
        Some("3") => 3,
        _ => panic!("expected terrain profile 1, 2 or 3"),
    };
    std::fs::create_dir_all(&folder)?;
    let out = |suffix: &str| {
        File::create(folder.join(format!("roots-survey-{suffix}.csv"))).map(BufWriter::new)
    };
    let (hold, vault) = match env::args().nth(4).as_deref() {
        None => (false, false),
        Some("hold") => (true, false),
        Some("jump") => (true, true),
        _ => panic!("expected optional hold or jump"),
    };
    let holdout = env::args().nth(3).as_deref() == Some("validate");
    let starts_only = holdout || env::args().nth(3).as_deref() == Some("starts");
    let seeds: Vec<i64> = if holdout {
        include_str!("../../../tests/river-timber-holdout.txt")
            .lines()
            .map(|x| x.parse().unwrap())
            .collect()
    } else {
        (-256i64..256).chain(HOLD).chain(FRESH).collect()
    };
    let mut starts = out("starts")?;
    let mut regions = out("regions")?;
    let mut table = out("habitats")?;
    let mut deep = out("zones")?;
    writeln!(deep,"seed,batch,size,window,left_x,top_y,y_offset,terrain_version,zone_id,cells,air,water,sand,stone,eligible,trl1_packets,trees,first_x,first_y")?;
    writeln!(starts,"seed,batch,size,spawn_x,spawn_y,starter_kit,tree_stage,tree_x,tree_y,species,hp,timber,bearing_dx,terrain_version,walk_result,harvest_x,harvest_y,harvest_wood,craft_tick,in_reach_tick,wood_tick,sale_tick")?;
    writeln!(
        regions,
        "seed,batch,size,window,left_x,top_y,y_offset,first_x,first_y,terrain_version,{HEADER}"
    )?;
    writeln!(table, "terrain_version,{HEADER}")?;
    let mut all = [Stats::default(); 20];
    let mut windows = 0;
    for size in Size::ALL {
        let (width, h) = size.dimensions();
        for &seed in &seeds {
            let mut w = settle(seed, size, profile);
            let mut p = [0; 28];
            w.grove_frame(&mut p);
            let extra = !(-256..256).contains(&seed);
            let batch = if holdout {
                "validation"
            } else if FRESH.contains(&seed) {
                "fresh"
            } else if extra {
                "holdout"
            } else {
                "corpus"
            };
            let x = w.x.floor() as i32;
            let y = (w.y + 0.72).round() as i32;
            let kit = p[3..6] == [120, 121, 122];
            let mut ticks = [-1; 4];
            let (result, hx, hy, wood) = walk(&mut w.clone(), p[26], hold, vault, &mut ticks);
            writeln!(
                starts,
                "{seed},{batch},{size:?},{x},{y},{kit},{},{},{},{},{},{},{},{profile},{result},{hx},{hy},{wood},{},{},{},{}",
                p[17], p[15], p[16], p[18], p[19], p[27], p[26],ticks[0],ticks[1],ticks[2],ticks[3]
            )?;
            if starts_only {
                continue;
            }
            // Regular 1-in-16 subsample plus every holdout. Slabs straddle
            // signed chunk boundaries. No scan grows with world dimensions.
            if !extra && seed.rem_euclid(16) != 0 {
                continue;
            }
            let terrain = TerrainProfile::new(w.continental_key().unwrap());
            let offset = w.world_plan().map_or_else(
                || terrain.column(0).unwrap().surface_y - 8,
                |plan| plan.y_offset,
            );
            let inner = (seed.rem_euclid(5) as i32 - 2) * 32 - 16;
            let lower = (h / 5).min(h / 4 - 33);
            let mut views = vec![
                ("west", -width / 2 + 16, None),
                ("west_hills", -width / 4 - 16, None),
                ("home", x - 16, None),
                ("east_hills", width / 4 - 16, None),
                ("east", width / 2 - 48, None),
                ("astral", inner, Some(h / 16 - 16)),
                ("lower_sky", inner, Some(lower)),
                ("roots", inner, Some(h * 7 / 16 - 16)),
                ("hollows", inner, Some(h * 9 / 16 - 16)),
                ("ages", inner, Some(h * 11 / 16 - 16)),
                ("crust", inner, Some(h * 13 / 16 - 16)),
                ("infernum", inner, Some(h * 15 / 16 - 28)),
            ];
            if let Some(plan) = w.world_plan() {
                let b = plan.depth_bands;
                views.extend([
                    ("clay_band", x - 16, Some(b.clay_top_y)),
                    ("sand_band", x - 16, Some(b.sand_top_y + 11)),
                    ("shale_band", x - 16, Some(b.shale_top_y)),
                ]);
            }
            for (name, left, abs) in views {
                let top = abs.map(|y| y - offset);
                let top_label = top
                    .map(|t| t.to_string())
                    .unwrap_or_else(|| "surface".into());
                windows += 1;
                let (bands, zones) = scan(&mut w, left, top, offset);
                for (id, z) in zones.into_iter().enumerate().skip(1) {
                    if z.cells == 0 {
                        continue;
                    }
                    let first = z
                        .first
                        .map_or_else(|| ",".into(), |(x, y)| format!("{x},{y}"));
                    writeln!(deep,"{seed},{batch},{size:?},{name},{left},{top_label},{offset},{profile},{id},{},{},{},{},{},{},{},{},{first}",z.cells,z.air,z.water,z.sand,z.stone,z.eligible,z.packet,z.trees)?;
                }
                for (k, b) in bands.into_iter().enumerate() {
                    if !b.present.contains(&true) {
                        continue;
                    }
                    let first = b
                        .first
                        .map_or_else(|| ",".to_string(), |(x, y)| format!("{x},{y}"));
                    let stats = b.summary();
                    all[k].add(stats);
                    writeln!(
                        regions,
                        "{seed},{batch},{size:?},{name},{left},{top_label},{offset},{first},{profile},{}",
                        stats.line(k)
                    )?;
                }
            }
        }
        println!("Scanned {size:?}. {windows} windows.");
    }
    for (k, s) in all.into_iter().enumerate() {
        writeln!(table, "{profile},{}", s.line(k))?;
    }
    Ok(())
}
