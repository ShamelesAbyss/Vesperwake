use eidolith::{genesis::Size, vesper_world::*, worldforge::WorldKey};
const SID: u64 = 91;
fn new_world(seed: i64) -> VesperWorld {
    let key = WorldKey {
        seed,
        size: Size::Tiny,
        id: [6; 16],
    };
    let mut w = VesperWorld::begin_continental_versioned(key, 2, SID).unwrap();
    assert_eq!(w.continental_key(), Some(key));
    assert_eq!(w.terrain_version(), 2);
    assert_eq!(w.world_plan().unwrap().version, 2);
    for _ in 0..30 {
        w.step_tick(0., false);
    }
    w
}
fn walk(w: &mut VesperWorld, col: i32) {
    for _ in 0..600 {
        let dx = col as f64 + 0.5 - w.x;
        if dx.abs() < 0.05 && w.is_grounded() {
            return;
        }
        w.step_tick((dx / 0.11).clamp(-1., 1.), false);
    }
    panic!("stuck at {},{}", w.x, w.y);
}
fn mine(w: &mut VesperWorld, x: i32, y: i32) {
    for _ in 0..150 {
        w.step_tick(0., false);
        let code = w.work_mine(SID, w.clock_ticks as u64, x, y);
        if code == MINE_MINED {
            return;
        }
        assert_eq!(code, MINE_WORKING, "at {},{} target {x},{y}", w.x, w.y);
    }
    panic!("timeout");
}
fn play(w: &mut VesperWorld, v: i32) {
    let p = w.wild_frame();
    assert!(!w.wild_use(SID + 1, p[10] as u32, v));
    assert!(
        w.wild_use(SID, p[10] as u32, v),
        "v={v} at {},{} {p:?}",
        w.x,
        w.y
    );
    assert!(!w.wild_use(SID, p[10] as u32, v));
}
fn idle(w: &mut VesperWorld, n: i32) {
    for _ in 0..n {
        w.step_tick(0., false);
    }
}
fn land(w: &mut VesperWorld) {
    for _ in 0..180 {
        w.step_tick(0., false);
        if w.is_grounded() {
            return;
        }
    }
    panic!("falling {}", w.y)
}

fn tap(w: &mut VesperWorld, v: i32) {
    let p = w.roots_frame(if v < 210 { 1 } else { 5 });
    assert!(p[3..7].contains(&v), "{v}: {p:?}");
    assert!(!w.roots_use(SID + 1, p[1] as u32, v));
    assert!(w.roots_use(SID, p[1] as u32, v));
    assert!(!w.roots_use(SID, p[1] as u32, v));
    let k = &w.roots.kit;
    assert_eq!(eidolith::kit::Kit::read(&k.encode()).as_ref(), Ok(k));
    assert!(k.valid_for(w));
}
fn select(w: &mut VesperWorld, n: i32) {
    for _ in 0..w.roots_frame(5)[27] {
        if w.roots_frame(5)[15] == n {
            return;
        }
        tap(w, 211);
    }
    panic!("unknown {n}")
}

fn earned_harvest() -> VesperWorld {
    let mut w = new_world(40101);
    assert!(w.roots.kit.encode().is_empty());
    let f = w.roots_frame(5);
    assert_eq!(f[5], 0);
    assert!(!w.roots_use(SID, f[1] as u32, 212));
    for v in 120..=123 {
        tap(&mut w, v);
    }
    let tree = w.roots_frame(1)[26] + w.x.floor() as i32;
    walk(&mut w, tree);
    for _ in 0..w.roots_frame(1)[19] {
        tap(&mut w, 124);
        idle(&mut w, 12);
    }
    idle(&mut w, 12);
    tap(&mut w, 125);
    let timber = w.roots.timber;
    assert!(timber >= 8);
    walk(&mut w, -7);
    mine(&mut w, -5, 8);
    mine(&mut w, -6, 8);
    for d in 8..=13 {
        mine(&mut w, -7, d);
        land(&mut w);
    }
    mine(&mut w, -8, 13);
    mine(&mut w, -6, 13);
    assert_eq!(w.roots.timber, timber);
    w
}

#[path = "kit/steel.rs"]
mod steel;
#[path = "kit/recurve.rs"]
mod recurve;

#[test]
fn harvest_carve_load_and_hunt_without_fixture_stock() {
    let mut w = earned_harvest();
    let timber = w.roots.timber;
    let stock = w.inventory;
    select(&mut w, 2);
    tap(&mut w, 212);
    tap(&mut w, 213);
    assert_eq!(w.inventory[1], stock[1] - 1);
    select(&mut w, 3);
    tap(&mut w, 212);
    assert_eq!(w.roots.timber, timber - 3);
    assert_eq!(w.roots_frame(5)[18], 6);
    assert_eq!(&w.roots_frame(5)[21..23], &[2, 3]);
    // Fork before the hunt. All workshop ingredients come from this
    // expedition. The bench is optional on the unchanged first-hunt route.
    let mut bench = w.clone();
    select(&mut bench, 2);
    assert!(!bench.roots_frame(5)[3..7].contains(&226));
    select(&mut bench, 12);
    tap(&mut bench, 212);
    assert_eq!(bench.roots.timber, timber - 5);
    select(&mut bench, 2);
    tap(&mut bench, 226);
    assert_eq!(bench.roots.timber, timber - 7);
    assert_eq!(bench.roots_frame(5)[18], 18);
    select(&mut bench, 12);
    for _ in 0..3 {
        tap(&mut bench, 229)
    }
    assert_eq!(bench.roots.timber, timber - 4);
    assert_eq!(bench.roots_frame(5)[18], 0);
    assert_eq!(bench.roots_frame(5)[22], 0);
    assert!(!bench.roots_frame(5)[3..7].contains(&229));
    let b = bench.encode_save();
    let mut bench = VesperWorld::decode_save(&b, SID).unwrap();
    assert_eq!(bench.encode_save(), b);
    assert!(!bench.roots_frame(5)[3..7].contains(&225));
    let inv = bench.inventory;
    bench.hearth_damage(22);
    land(&mut bench);
    assert!(inv[1] > 0 && inv[2] > 0, "available {inv:?}");
    tap(&mut bench, 225);
    assert_eq!(bench.roots.hearth.hp, 100);
    assert_eq!(bench.inventory[1], inv[1] - 1);
    assert_eq!(bench.inventory[2], inv[2] - 1);
    assert!(!bench.roots_frame(5)[3..7].contains(&225));
    let mut swap = w.clone();
    select(&mut swap, 6);
    tap(&mut swap, 212);
    tap(&mut swap, 213);
    assert_eq!(swap.roots_frame(5)[21], 0);
    assert_eq!(swap.roots_frame(5)[26], 1);
    select(&mut swap, 2);
    tap(&mut swap, 213);
    assert_eq!(swap.roots_frame(5)[26], 0);
    // Fork the player's actual harvest. Never seed gear, ammo or progress.
    select(&mut swap, 1);
    tap(&mut swap, 212);
    check_loadouts(&swap);
    play(&mut w, 81);
    idle(&mut w, 18);
    play(&mut w, 83);
    walk(&mut w, -12);
    check_hunt_refuses_fitting(&w);
    play(&mut w, 85);
    let p = w.roots_frame(5);
    assert!(!w.roots_use(SID, p[1] as u32, 214));
    assert_eq!(w.roots_frame(0x3000_0004), [0; 28]);
    let mut shots = 0;
    for _ in 0..3000 {
        idle(&mut w, 1);
        let p = w.wild_frame();
        match p[14] {
            1 => play(&mut w, if p[19] % 2 == 1 { 86 } else { 87 }),
            3 if p[8] == 88 => {
                play(&mut w, 88);
                shots += 1;
                assert_eq!(w.roots_frame(5)[18], 6 - shots);
                if shots == 1 {
                    assert_eq!(w.wild_frame()[12], 111);
                }
            }
            4 => {
                play(&mut w, 89);
                break;
            }
            _ => (),
        }
    }
    assert_eq!(w.wild_frame()[23], 1);
    assert_eq!(shots, 3);
    // The claim itself earns the sickle pattern on this ordinary harvest route.
    select(&mut w, 27);
    assert_eq!(w.roots_frame(5)[25], 10);
    select(&mut w, 12);
    tap(&mut w, 212);
    select(&mut w, 27);
    tap(&mut w, 212);
    tap(&mut w, 213);
    let b = w.encode_save();
    let reopened = VesperWorld::decode_save(&b, SID).unwrap();
    assert_eq!(reopened.roots_frame(5)[21], 27);
    assert_eq!(reopened.encode_save(), b);
}

#[test]
fn armory_checks_victory_provenance_and_material_costs() {
    use eidolith::cataclysm::{Blight, Boss, Difficulty, History};
    let mut w = new_world(40101);
    w.roots.timber = 10;
    w.inventory[1] = 1;
    w.inventory[3] = 2;
    w.inventory[4] = 1;
    w.copper = 2;
    w.iron = 1;
    w.tool_tier = 2;
    select(&mut w, 12);
    tap(&mut w, 212);
    select(&mut w, 26);
    let page = w.roots_frame(5);
    assert_eq!((page[25], page[13], page[14]), (6, 1, 2));
    let before = w.encode_save();
    assert!(!w.roots_use(SID, page[1] as u32, 212));
    assert_eq!(before, w.encode_save());
    w.iron = 2;
    tap(&mut w, 212);
    tap(&mut w, 213);
    assert_eq!((w.roots.timber, w.copper, w.iron), (6, 1, 0));
    let mut h = History::new(
        eidolith::wild::identity(w.continental_key().unwrap()),
        Difficulty::Medium,
        Blight::Nullbloom,
    );
    for (n, boss) in [(27, Boss::FenCrown), (28, Boss::BellEater)] {
        select(&mut w, n);
        let page = w.roots_frame(5);
        assert_eq!(page[25], 15);
        assert!(!w.roots_use(SID, page[1] as u32, 212));
        let prior = w.clone();
        h.defeat(boss).unwrap();
        w.wild.history = Some(h.clone());
        tap(&mut w, 212);
        tap(&mut w, 213);
        assert!(!w.roots.kit.valid_for(&prior));
        assert_eq!(w.roots_frame(5)[21], n);
        let view = w.roots_frame(7);
        assert_eq!((view[if n == 27 { 19 } else { 22 }] as u32) >> 24, 0xe9);
        assert_eq!(view[3] >> 17, n);
    }
    assert_eq!((w.roots.timber, w.copper, w.inventory[4]), (3, 0, 0));
}

#[test]
fn bench_gear_and_capacity_rejections_are_atomic() {
    let mut w = new_world(40101);
    w.roots.timber = 100;
    w.inventory[1] = 30;
    w.inventory[3] = 30;
    w.inventory[4] = 30;
    w.copper = 10;
    w.iron = 15;
    w.tool_tier = 2;
    select(&mut w, 13);
    assert_eq!(w.roots_frame(5)[25], 10);
    select(&mut w, 1);
    for n in 1..=16 {
        select(&mut w, n);
        tap(&mut w, 212);
        if n != 12 && w.roots_frame(5)[6] == 213 {
            tap(&mut w, 213);
        }
    }
    assert_eq!(w.roots_frame(5)[21], 16);
    assert_eq!(w.roots_frame(5)[23], 4);
    assert_eq!(w.roots_frame(5)[26], 2);
    // The bench uses the loaded grade. Only a complete pair of batches fits.
    let mut bench = w.clone();
    select(&mut bench, 2);
    let iron = bench.iron;
    let wood = bench.roots.timber;
    for _ in 0..4 {
        tap(&mut bench, 226)
    }
    assert_eq!(bench.iron, iron - 8);
    assert_eq!(bench.roots.timber, wood - 8);
    assert_eq!(bench.roots_frame(5)[20], 54);
    let p = bench.roots_frame(5);
    let before = bench.encode_save();
    assert!(!bench.roots_use(SID, p[1] as u32, 226));
    assert_eq!(bench.encode_save(), before);
    select(&mut bench, 5);
    tap(&mut bench, 212);
    assert_eq!(bench.roots_frame(5)[20], 60);
    select(&mut w, 5);
    for _ in 0..9 {
        tap(&mut w, 212);
    }
    assert_eq!(w.roots_frame(5)[20], 60);
    let p = w.roots_frame(5);
    let before = (w.roots.timber, w.iron, w.roots.kit.encode());
    assert!(!w.roots_use(SID, p[1] as u32, 212));
    assert_eq!((w.roots.timber, w.iron, w.roots.kit.encode()), before);
    let mut bad = before.2;
    for i in 1..bad.len() {
        assert!(eidolith::kit::Kit::read(&bad[..i]).is_err());
    }
    bad[15] = 61;
    assert!(eidolith::kit::Kit::read(&bad).is_err());
    bad[15] = 60;
    bad[12] |= 1;
    assert!(eidolith::kit::Kit::read(&bad).is_err());
    select(&mut w, 20);
    assert_eq!(w.roots_frame(5)[25], 11);
}

// As in the two forge branches below, isolate the late age and starting
// location. Work only the adjacent exposed face on original Deep Country rock.
#[test]
fn prospect_both_walls_without_losing_footing() {
    use eidolith::cataclysm::{Blight, Boss, Difficulty, History};
    for (dir, verb) in [(-1, 227), (1, 228)] {
        let mut w = new_world(40101);
        let mut h = History::new(
            eidolith::wild::identity(w.continental_key().unwrap()),
            Difficulty::Medium,
            Blight::Nullbloom,
        );
        for b in Boss::ALL {
            h.defeat(b);
        }
        w.wild.history = Some(h.clone());
        w.tool_tier = 2;
        select(&mut w, 17);
        let offset = w.world_plan().unwrap().y_offset;
        let mut found = false;
        'mine: for y in 40..510 {
            for x in -510..510 {
                let row = y - offset;
                let col = x - dir;
                if h.deposit(x, y, false).is_none()
                    || w.tile(x, row) != TILE_STONE
                    || w.tile(col, row) != TILE_AIR
                    || w.tile(col, row - 1) != TILE_AIR
                    || w.tile(col, row + 1) == TILE_AIR
                {
                    continue;
                }
                w.x = col as f64 + 0.5;
                w.y = row as f64 + 0.279;
                let p = w.roots_frame(5);
                if !p[3..7].contains(&verb) {
                    continue;
                }
                let grade = (p[14] >> if dir < 0 { 0 } else { 2 }) & 3;
                assert!((1..=2).contains(&grade));
                w.tool_tier = 1;
                assert!(!w.roots_use(SID, p[1] as u32, verb));
                w.tool_tier = 2;
                let feet = w.tile(col, row + 1);
                tap(&mut w, verb);
                assert_eq!(w.tile(x, row), TILE_AIR);
                assert_eq!(w.tile(col, row + 1), feet);
                assert!(w.is_grounded());
                assert_eq!(
                    w.roots_frame(5)[9],
                    if grade == 1 { 1 << 24 } else { 1 << 16 }
                );
                assert!(!w.roots_frame(5)[3..7].contains(&verb));
                assert_eq!(w.place(SID, 555, x, row, TILE_STONE), PLACE_READY);
                assert!(
                    !w.roots_frame(5)[3..7].contains(&verb),
                    "replacing stone regenerated a vein"
                );
                found = true;
                break 'mine;
            }
        }
        assert!(found, "no exposed seam for {verb}");
    }
}

// Fixture-local positioning and victories isolate the two post-Ascension recipe branches.
// The floors, minerals, prices, command dispatch, debit and equipment are production paths.
#[test]
fn forge_requires_real_exposed_deposits_and_the_right_blight() {
    use eidolith::cataclysm::{Blight, Boss, Difficulty, History, Mineral};
    for blight in [Blight::Nullbloom, Blight::GildedRot] {
        let mut w = new_world(40101);
        let mut h = History::new(
            eidolith::wild::identity(w.continental_key().unwrap()),
            Difficulty::Medium,
            blight,
        );
        for b in Boss::ALL {
            h.defeat(b);
        }
        w.wild.history = Some(h.clone());
        w.tool_tier = 2;
        select(&mut w, 17);
        let offset = w.world_plan().unwrap().y_offset;
        let mut ore = [0, 0];
        let mut event = 100;
        'outer: for y in 0..510 {
            for x in -512..512 {
                let i = if y >= 415 { 1 } else { 0 };
                if ore[i] >= [17, 11][i] {
                    continue;
                }
                if h.deposit(x, y, false) != Some([Mineral::MoonSilver, Mineral::Dawnslag][i]) {
                    continue;
                }
                let row = y - offset;
                if w.tile(x, row) != TILE_STONE {
                    continue;
                }
                // Start at a real opening and mine intervening rock. Natural
                // obsidian seams are seldom already exposed on both tiles.
                let Some(start) = (row - 80..=row)
                    .rev()
                    .find(|&r| w.tile(x, r - 1) == TILE_AIR && w.tile(x, r - 2) == TILE_AIR)
                else {
                    continue;
                };
                if (start..row).any(|r| w.tile(x, r) == TILE_BEDROCK) {
                    continue;
                }
                w.x = x as f64 + 0.5;
                for r in start..row {
                    w.y = r as f64 - 0.721;
                    if w.tile(x, r) != TILE_AIR {
                        assert!(w.mine(SID, event, x, r));
                        event += 1;
                    }
                }
                w.y = row as f64 - 0.721;
                if w.roots_frame(5)[5] != 212 {
                    continue;
                }
                assert_eq!(w.roots_frame(5)[13], i as i32 + 1);
                tap(&mut w, 212);
                assert_eq!(w.tile(x, row), TILE_AIR);
                ore[i] += 1;
                if ore == [17, 11] {
                    break 'outer;
                }
            }
        }
        assert_eq!(ore, [17, 11]);
        w.inventory[4] = 5;
        w.inventory[1] = 5;
        let dark = blight == Blight::Nullbloom;
        select(&mut w, if dark { 18 } else { 19 });
        for _ in 0..5 {
            tap(&mut w, 212);
        }
        for n in 20..=25 {
            select(&mut w, n);
            if n == if dark { 23 } else { 22 } {
                assert_eq!(w.roots_frame(5)[5], 0);
                assert_eq!(w.roots_frame(5)[13], 1, "opposite blight");
                continue;
            }
            tap(&mut w, 212);
            if n != 20 {
                tap(&mut w, 213);
            }
        }
        assert_eq!(w.roots_frame(5)[9], 0);
        assert_eq!(w.roots_frame(5)[26], if dark { 2 } else { 0 });
        assert!(!w.roots.kit.valid_for(&new_world(40101)));
        let mut b = w.roots.kit.encode();
        b[20..24].copy_from_slice(&i32::MIN.to_be_bytes());
        assert!(!eidolith::kit::Kit::read(&b).unwrap().valid_for(&w));
    }
}

#[test]
fn pattern_index_is_a_read_only_view_and_selects_only_a_cursor() {
    let mut w = new_world(40101);
    let initial = w.encode_save();
    let list = w.roots_frame(7);
    assert_eq!(list[0], 0x52525431);
    assert_eq!(list[2], 1);
    assert_eq!(w.encode_save(), initial);
    let revision = list[1] as u32;
    assert!(!w.roots_use(SID + 1, revision, 231));
    assert!(!w.roots_use(SID, revision, 258));
    assert!(!w.roots_use(SID, revision, 230));
    assert_eq!(initial, w.encode_save());
    let pack = w.roots_frame(5);
    assert!(w.roots_use(SID, revision, 231));
    assert!(!w.roots_use(SID, revision, 254));
    let after = w.roots_frame(5);
    assert_eq!(after[15], 2);
    assert_eq!(after[16..24], pack[16..24]);
    let mut reloaded = VesperWorld::decode_save(&w.encode_save(), SID).unwrap();
    assert_eq!(reloaded.roots_frame(7)[2], 2);
    for n in 1..=28 {
        let view = reloaded.roots_frame(7);
        assert!(reloaded.roots_use(SID, view[1] as u32, 229 + n));
        let page = reloaded.roots_frame(5);
        assert_eq!(page[15], n);
        let reason = if n <= 25 {
            view[(2 + n) as usize] & 255
        } else {
            (view[[14, 19, 22][(n - 26) as usize]] >> 24) & 31
        };
        assert_eq!(page[25], reason);
    }
    let mut old = VesperWorld::begin_continental(w.continental_key().unwrap(), SID).unwrap();
    assert_eq!(old.roots_frame(7), [0; 28]);
    assert!(!old.roots_use(SID, 0, 231));
}

fn check_hunt_refuses_fitting(w: &VesperWorld) {
    let mut rt = eidolith::runtime::EidolithRuntime::new(Default::default()).unwrap();
    let sid = rt.vesper_decode(&w.encode_save()).unwrap();
    assert!(rt.road_use(sid, rt.vesper().wild_frame()[10] as u32, 85, 0));
    let rev = rt.presentation_page(7)[1] as u32;
    let save = rt.vesper_encode();
    assert_eq!(rt.presentation_page(0x3000_0004), [0; 28]);
    assert!(!rt.road_use(sid, rev, 280, 4));
    assert_eq!(rt.vesper_encode(), save);
}

fn check_loadouts(w: &VesperWorld) {
    use eidolith::runtime::EidolithRuntime;
    let mut rt = EidolithRuntime::new(Default::default()).unwrap();
    let sid = rt.vesper_decode(&w.encode_save()).unwrap();
    const FIT: i32 = 0x3000_0000;
    const GUARD: i32 = 1 | 32;
    const ARCHER: i32 = 2 | 4;
    let before = rt.vesper_encode();
    let index = rt.presentation_page(7);
    let rev = index[1] as u32;
    let guard = rt.presentation_page(FIT | GUARD);
    assert_eq!(&guard[..4], &[FIT | GUARD, index[1], 5, 10]);
    assert_eq!((guard[5], guard[10], guard[14]), (1, 1, 125));
    let archer = rt.presentation_page(FIT | ARCHER);
    assert_eq!((archer[2], archer[11], archer[14]), (8, 3, 115));
    assert_eq!(rt.presentation_page(0x484b_0000), [0; 28]);
    assert_eq!(rt.presentation_page(7), index);
    for invalid in [0, 2, 8 | 4, 1 | ARCHER, ARCHER | 32, 1 << 27, 1 << 11] {
        assert_eq!(rt.presentation_page(FIT | invalid), [0; 28]);
        assert!(!rt.road_use(sid, rev, 280, invalid));
    }
    for invalid in [i32::MIN, -1, 1 << 28, FIT | GUARD, i32::MAX] {
        assert!(!rt.road_use(sid, rev, 280, invalid));
    }
    assert!(!rt.road_use(sid + 1, rev, 280, GUARD));
    assert!(!rt.road_use(sid, rev, 280, ARCHER)); // no-op
    assert_eq!(rt.vesper_encode(), before);
    assert!(rt.road_use(sid, rev, 280, GUARD));
    let outfit = rt.presentation_page(5);
    assert_eq!(outfit[17], GUARD);
    assert_eq!(outfit[18], 6);
    assert_eq!(outfit[26], 1);
    assert!(!rt.road_use(sid, rev, 280, ARCHER));
    let mut resumed = EidolithRuntime::new(Default::default()).unwrap();
    let fresh = resumed.vesper_decode(&rt.vesper_encode()).unwrap();
    assert_eq!(resumed.presentation_page(5)[17], GUARD);
    let rev = resumed.presentation_page(7)[1] as u32;
    assert!(resumed.road_use(fresh, rev, 280, ARCHER));
    let loaded = resumed.presentation_page(5);
    assert_eq!(loaded[17], ARCHER);
    assert_eq!(&loaded[18..23], &[6, 0, 0, 2, 3]);
    assert_eq!(loaded[16], outfit[16]);
    assert_eq!(resumed.vesper().inventory, w.inventory);
    let mut fallen = w.clone();
    fallen.hearth_damage(100);
    assert_eq!(fallen.roots.hearth.hp, 0);
    let sid = resumed.vesper_decode(&fallen.encode_save()).unwrap();
    let rev = resumed.presentation_page(7)[1] as u32;
    let dead_save = resumed.vesper_encode();
    assert_eq!(resumed.presentation_page(FIT | GUARD), [0; 28]);
    assert!(!resumed.road_use(sid, rev, 280, GUARD));
    assert_eq!(resumed.vesper_encode(), dead_save);
}
