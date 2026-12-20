//! The Classic rows inspect natural terrain. GENESIS rows are independent
//! planner probes, not client worlds or claims of playability.
use eidolith::cataclysm::{Blight, Boss, Difficulty, History, Identity};
use eidolith::chunk::{Chunk, CHUNK_SIDE};
use eidolith::genesis::{Size, World, VERSION};
use eidolith::vesper_world::*;
use eidolith::water_sites::*;
use std::collections::BTreeSet;
use std::fmt::Write;

struct Genesis(World);
impl Catchment for Genesis {
    fn seed(&self) -> i64 {
        self.0.seed
    }
    fn generation(&self) -> u32 {
        0x47000000 | (u32::from(VERSION) << 8) | (self.0.size as u32)
    }
    fn elevation(&self, x: i32) -> Option<i32> {
        self.0.surface(x)
    }
}

fn row(
    csv: &mut String,
    probe: &impl Catchment,
    kind: &str,
    start: i32,
    area: &str,
    threats: &str,
    arrival: Option<i64>,
) -> usize {
    let seed = probe.seed();
    let batch = if (-256..=255).contains(&seed) {
        "core"
    } else if [i64::MAX, i64::MIN].contains(&seed) {
        "limit"
    } else {
        "holdout"
    };
    let spawn = if kind == "Classic" {
        "clear"
    } else {
        "generator_only"
    };
    let Some(s) = western(probe) else {
        writeln!(
            csv,
            "{kind},{seed},{area},{start},None,,,,,,,,,,,,,no_shelf,{threats},{batch},{spawn},none,,,"
        )
        .unwrap();
        return 0;
    };
    let mut ascent = 0;
    let mut descent = 0;
    let mut first = None;
    // Classic may choose a safe spawn to either side of the mill.
    let dir = (s.x - start).signum();
    let mut x = start;
    while x != s.x {
        let prev = x;
        x += dir;
        let d = probe.elevation(x).unwrap() - probe.elevation(prev).unwrap();
        if d < 0 && first.is_none() {
            first = Some(x);
        }
        ascent += (-d).max(0);
        descent += d.max(0);
    }
    let a = if s.place_a() { "brace" } else { "drain" };
    let b = if s.place_b() { "dam" } else { "bypass" };
    let left = s.x.min(s.x + 3 * s.side);
    let owner = Chunk::from_world(s.x, s.y).x;
    let crossing = Chunk::from_world(left, s.y).x != Chunk::from_world(left + 3, s.y).x;
    let first = first
        .map(|x| x.to_string())
        .unwrap_or_else(|| "level".into());
    let material = if kind == "Classic" {
        "moss"
    } else {
        "unverified"
    };
    let bearing = match dir {
        -1 => "west",
        1 => "east",
        _ => "here",
    };
    let tick = arrival.map(|t| t.to_string()).unwrap_or_default();
    let approach = if kind != "Classic" {
        "unverified"
    } else if ascent == 0 {
        "walk"
    } else {
        "jump"
    };
    let source = if kind == "Classic" {
        "metered_pulse"
    } else {
        "planned_inlet"
    };
    writeln!(csv,
        "{kind},{seed},{area},{start},{:?},{:016x},{},{},{owner},{crossing},{ascent},{descent},{source}@{}:{},{a}@{}:{},{b}@{}:{},pick,{material},{first},{threats},{batch},{spawn},{approach},{},{bearing},{tick}",
        s.family,s.id,s.x,s.y,s.source.0,s.source.1,s.a.0,s.a.1,s.b.0,s.b.1,ascent+descent
    ).unwrap();
    s.family as usize
}

#[test]
fn catchment_lab() {
    let mut csv=String::from("generator,seed,preset,origin_x,family,id,wheel_x,foundation_y,owner_chunk,cross_chunk,ascent,descent,inlet,socket_a,socket_b,tool,first_material,first_upstep_x,regent,batch,spawn,approach,total_relief,bearing,arrival_tick\n");
    let mut totals = [[0; 4]; 8];
    let mut relative = BTreeSet::new();
    let mut crossed = 0;
    let mut flats = 0;
    // Fixed after the three site rules were chosen. Holdouts sampled from OS entropy.
    let extra = [
        i64::MIN,
        i64::MAX,
        8105479177246660938,
        -363312755351812273,
        -14346271779826366,
        6601887811346117335,
        -4776049306016218763,
        2052112257343581282,
        2660972563559816643,
        -3765621362934838503,
    ];
    for seed in (-256i64..256).chain(extra) {
        let core = (-256..256).contains(&seed);
        let w = VesperWorld::begin(seed, 1);
        let start = w.x.floor() as i32;
        assert_eq!(w.tile(start, w.surface(start)), TILE_MOSS);
        assert!(!w.blocked(w.x, w.y));
        let lane = 6 + seed.rem_euclid(4) as i32;
        let flat = w.surface(lane) == w.surface(lane + 3);
        flats += usize::from(flat && core);
        let kind = row(
            &mut csv,
            &w,
            "Classic",
            start,
            "legacy",
            if flat { "flat" } else { "slope" },
            western(&w).map(|s| {
                let mut traveler = w.clone();
                walk(&mut traveler, s.x);
                assert_eq!(traveler.inventory, [0; 6]);
                assert_eq!(traveler.edit_count(), 0);
                traveler.clock_ticks
            }),
        );
        totals[0][kind] += usize::from(core);
        if let Some(s) = western(&w) {
            assert_eq!(s.inspect(&w).fault, Fault::NeedsRepair);
            let owner = s.x.div_euclid(CHUNK_SIDE);
            if core {
                relative.insert(s.x - start);
            }
            assert!(s.overlaps(owner * CHUNK_SIDE, CHUNK_SIDE as u32));
            let clipped = |cx| {
                if s.overlaps(cx * CHUNK_SIDE, CHUNK_SIDE as u32) {
                    Some((cx, s.id))
                } else {
                    None
                }
            };
            let west: BTreeSet<_> = (-4..=0).filter_map(clipped).collect();
            let east: BTreeSet<_> = (-4..=0).rev().filter_map(clipped).collect();
            assert_eq!(west, east);
            assert_eq!(
                west.len(),
                1 + usize::from(owner != (s.x + 3 * s.side).div_euclid(CHUNK_SIDE))
            );
            if core {
                crossed += west.len() - 1;
            }
            assert_eq!(
                western(&VesperWorld::decode_save(&w.encode_save(), 2).unwrap()),
                Some(s)
            );
        }
        for size in Size::ALL {
            let world = World { size, seed };
            let g = Genesis(world);
            let kind = row(
                &mut csv,
                &g,
                "GENESIS",
                0,
                &format!("{size:?}"),
                "unverified",
                None,
            );
            totals[1 + size as usize][kind] += usize::from(core);
            if size == Size::Tiny {
                for blight in [Blight::Nullbloom, Blight::GildedRot] {
                    let history = History::new(
                        Identity {
                            world,
                            slot_id: seed as u128,
                        },
                        Difficulty::Medium,
                        blight,
                    );
                    assert!(history.admits(Boss::FenCrown));
                    assert_eq!(western(&Genesis(history.identity().world)), western(&g));
                }
            }
        }
    }
    println!("CLASSIC 512 seeds: {flats} flat Regent lanes, {crossed} crossing works, {} distinct offsets. None / High / Orchard / Dry by Classic then GENESIS sizes: {totals:?}",relative.len());
    assert_eq!(flats, 250);
    assert!(relative.len() > 40 && crossed > 0);
    assert!(totals[0][1..].iter().all(|&n| n >= 5));
    assert_eq!(csv.lines().count(), 4177);
    assert!(csv.lines().all(|line| line.split(',').count() == 25));
    if let Some(dest) = std::env::var_os("VESPER_SITE_CSV") {
        std::fs::write(dest, csv).unwrap();
    }
}

fn walk(w: &mut VesperWorld, to: i32) {
    for tick in 0..3200 {
        let d = to as f64 + 0.5 - w.x;
        if d.abs() < 0.08 && w.is_grounded() {
            return;
        }
        // Ascend only at a visible rise. Jumping in place then steering works
        // on the last step even where the player cannot run up it.
        let dir = d.signum() as i32;
        let ahead = (w.x + dir as f64 * 0.41).floor() as i32;
        let rise = w.surface(ahead) < (w.y + 0.72).round() as i32;
        let jump = rise && w.is_grounded() && tick % 2 == 0;
        w.step_tick((d / 0.11).clamp(-1., 1.), jump);
    }
    panic!(
        "seed {} stranded at x={} y={} while approaching {to}",
        w.seed, w.x, w.y
    );
}

fn cut(w: &mut VesperWorld, p: Cell) {
    let id = w.last_edit_event_id + 1;
    w.step_tick(0., false);
    assert_eq!(
        w.work_mine(w.world_session_id, id, p.0, p.1),
        MINE_MINED,
        "seed {}, target {p:?}",
        w.seed
    );
}
fn set_moss(w: &mut VesperWorld, p: Cell) {
    assert_eq!(
        w.place(
            w.world_session_id,
            w.last_edit_event_id + 1,
            p.0,
            p.1,
            TILE_MOSS
        ),
        PLACE_READY
    );
}

#[test]
fn approach_repair_damage_and_reopen() {
    let mut done = [0; 4];
    for seed in (0..256).chain(-256..0) {
        let mut fresh = VesperWorld::begin(seed, 1);
        let Some(s) = western(&fresh) else { continue };
        let count = &mut done[s.family as usize];
        if *count >= 4 {
            continue;
        }
        *count += 1;
        walk(&mut fresh, s.x);
        assert_eq!(fresh.inventory, [0; 6]);
        for (route, target, place) in [(1, s.a, s.place_a()), (2, s.b, s.place_b())] {
            let mut w = fresh.clone();
            if place {
                let bank = s.x - 2 * s.side;
                let floor = w.surface(bank);
                cut(&mut w, (bank, floor));
                set_moss(&mut w, target);
            } else {
                cut(&mut w, target);
            }
            let rated = s.inspect(&w);
            assert_eq!(rated.route, route);
            assert_eq!(rated.fault, Fault::Ready, "seed {seed} {s:?}");
            assert!((1..=1_000).contains(&rated.flow));
            for available in [0, 1, 7, 300, 1000, u16::MAX] {
                assert!(s.with_supply(&w, available).flow <= available.min(1000));
            }
            assert_eq!(s.with_supply(&w, 0).flow, 0);
            assert_eq!(s.inspect(&fresh).flow, 0);
            let bytes = w.encode_save();
            // Vary decorative sampling independently from the world facts.
            for piece in -24..24 {
                let _ = s.weathering(piece);
            }
            assert_eq!(w.encode_save(), bytes);
            assert_eq!(s.inspect(&w), rated);
            let mut other = VesperWorld::begin(seed, 95);
            walk(&mut other, s.x);
            while other.clock_ticks < w.clock_ticks {
                other.step_tick(0., false);
            }
            assert_eq!(western(&other), Some(s));
            assert_eq!(s.inspect(&other).route, 0);
            assert_eq!(other.edit_count(), 0);
            let mut loaded = VesperWorld::decode_save(&bytes, 2).unwrap();
            assert_eq!(loaded.encode_save(), bytes);
            assert_eq!(western(&loaded), Some(s));
            assert_eq!(s.inspect(&loaded), rated);
            println!("seed={seed} {:?} x={} tick={} session={} route={route} target={target:?} place={place} wet={} stock={:?} reopened",s.family,s.x,w.clock_ticks,loaded.world_session_id,rated.flow,loaded.inventory);
            if place {
                cut(&mut loaded, target);
            } else {
                set_moss(&mut loaded, target);
            }
            assert_eq!(s.inspect(&loaded).fault, Fault::NeedsRepair);
            w.step_tick(0., true);
            cut(&mut w, (s.x, s.y));
            assert_eq!(s.inspect(&w).fault, Fault::MissingBase);
            assert_eq!(western(&w), Some(s));
            set_moss(&mut w, (s.x, s.y));
            assert_eq!(s.inspect(&w), rated);
        }
    }
    assert_eq!(done, [0, 4, 4, 4]);
}

#[test]
fn drain_survives_rain_and_reports_obstructions() {
    let mut w = VesperWorld::begin(0, 1);
    let s = western(&w).unwrap();
    assert_eq!(s.family, Family::DrownedOrchard);
    walk(&mut w, s.x);
    cut(&mut w, s.a);
    let ready = s.inspect(&w);
    assert_eq!(ready.fault, Fault::Ready);
    let bank = s.x - s.side;
    let floor = w.surface(bank);
    cut(&mut w, (bank, floor));
    // Wait for a natural recovery of neighboring bare soil in the same rain.
    for _ in 0..(WEATHER_TICKS * 12) {
        w.step_tick(0., false);
        if w.tile(bank, floor) == TILE_MOSS {
            break;
        }
    }
    assert_eq!(w.tile(bank, floor), TILE_MOSS);
    assert_eq!(w.tile(s.a.0, s.a.1), TILE_AIR);
    assert_eq!(s.inspect(&w), ready);
    set_moss(&mut w, s.source);
    assert_eq!(s.inspect(&w).fault, Fault::BlockedInlet);
    cut(&mut w, s.source);
    w.step_tick(0., true);
    for _ in 0..6 {
        w.step_tick(0., false);
    }
    set_moss(&mut w, (s.x, s.y - 1));
    assert_eq!(s.inspect(&w).fault, Fault::BlockedWheel);
    cut(&mut w, (s.x, s.y - 1));
    assert_eq!(s.inspect(&w), ready);
}

#[test]
fn reopened_drain_at_rain_radius() {
    for seed in [-171, 72] {
        let mut w = VesperWorld::begin(seed, 1);
        let site = western(&w).unwrap();
        assert_eq!(site.b.0, -17);
        walk(&mut w, site.x);
        cut(&mut w, site.b);
        walk(&mut w, -5);
        let mut reopened = VesperWorld::decode_save(&w.encode_save(), 2).unwrap();
        for _ in 0..(WEATHER_TICKS * 12) {
            reopened.step_tick(0., false);
        }
        assert_eq!(reopened.tile(site.b.0, site.b.1), TILE_AIR, "seed {seed}");
    }
}

#[test]
fn bounded_search_never_invents_a_shelf() {
    struct Missing(std::cell::Cell<usize>);
    impl Catchment for Missing {
        fn seed(&self) -> i64 {
            8
        }
        fn generation(&self) -> u32 {
            12
        }
        fn elevation(&self, x: i32) -> Option<i32> {
            assert!((-92..=-12).contains(&x));
            self.0.set(self.0.get() + 1);
            (x % 3 != 0).then_some(1)
        }
    }
    let g = Missing(std::cell::Cell::new(0));
    assert_eq!(western(&g), None);
    assert_eq!(g.0.get(), 81);
}

#[test]
fn same_crossing_from_opposite_threads() {
    let first = std::thread::spawn(|| {
        let w = VesperWorld::begin(5, 1);
        let mut pieces = Vec::new();
        for k in -4..=0 {
            if let Some(s) = western(&w).filter(|s| s.overlaps(k * CHUNK_SIDE, CHUNK_SIDE as u32)) {
                pieces.push((k, s.id, s.weathering(k)));
            }
        }
        pieces
    });
    let w = VesperWorld::begin(5, 2);
    let mut later = Vec::new();
    for k in (-4..=0).rev() {
        if let Some(s) = western(&w).filter(|s| s.overlaps(k * CHUNK_SIDE, CHUNK_SIDE as u32)) {
            later.push((k, s.id, s.weathering(k)));
        }
    }
    later.reverse();
    assert_eq!(later.len(), 2);
    assert_eq!(later, first.join().unwrap());
}
