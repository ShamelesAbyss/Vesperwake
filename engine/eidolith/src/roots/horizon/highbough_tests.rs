// SPDX-License-Identifier: Apache-2.0
//! Sight Moonfir from the approach, trade one earned log for a lamp and
//! replant the orchard. Both lamp orientations use the surveyed shoulder.
use super::{hike, VesperWorld, TILE_LUMEN};

fn wait(w: &mut VesperWorld, n: i32) {
    for _ in 0..n {
        w.step_tick(0., false);
    }
}

fn walk(w: &mut VesperWorld, x: i32) {
    let mut jump = false;
    for _ in 0..1500 {
        let before = w.x;
        let dx = f64::from(x) + 0.5 - before;
        if dx.abs() < 0.05 && w.is_grounded() {
            return;
        }
        w.step_tick((dx / 0.11).clamp(-1., 1.), jump);
        jump = !jump && (w.x - before).abs() < 0.01;
    }
    panic!("seed {} stalled on the way to {x}", w.seed);
}

fn use_offer(w: &mut VesperWorld, page: i32, verb: i32) {
    let p = w.roots_frame(page);
    assert!(p[3..7].contains(&verb), "{verb} absent in {p:?}");
    assert!(w.roots_use(w.world_session_id, p[1] as u32, verb));
    assert!(!w.roots_use(w.world_session_id, p[1] as u32, verb));
}

fn fell(w: &mut VesperWorld, x: i32) {
    let tree = w.roots_frame(1);
    assert_eq!(tree[15], x);
    assert!(matches!(tree[17], 2 | 3));
    for _ in 0..tree[19] {
        use_offer(w, 1, 124);
        wait(w, 15);
    }
    wait(w, 30);
    let pile = w.roots_frame(1);
    assert_eq!((pile[15], pile[17], pile[27]), (x, 5, tree[27]));
    assert_eq!((pile[8], pile[25]), (tree[8], tree[25]));
}

fn collect(w: &mut VesperWorld, extra: bool) {
    let p = w.roots_frame(1);
    assert!(p[27] > 0);
    use_offer(w, 1, 125);
    let now = w.roots_frame(1);
    assert_eq!(now[8], p[8] + p[27]);
    assert_eq!(now[25], p[25] + 1 + i32::from(extra));
    assert!(!now[3..7].contains(&125));
}

fn approach(seed: i64, center: i32, y: i32, hand: i32) -> VesperWorld {
    let mut w = hike::landing(seed);
    wait(&mut w, 30);
    assert_eq!(w.inventory, [0; 6]);
    let sign = w.roots_frame(119);
    assert_eq!(&sign[4..6], &[center, y]);
    assert_eq!(sign[24] & 1, 0);
    assert_eq!(sign[23] & 1, 1);
    assert_eq!(sign[22] & 1, i32::from(hand > 0));
    let spawn = w.x.floor() as i32;
    let starter = spawn + 4 * (center - spawn).signum();
    for v in 120..=123 {
        use_offer(&mut w, 1, v);
    }
    walk(&mut w, starter);
    fell(&mut w, starter);
    collect(&mut w, false);
    walk(&mut w, spawn);
    use_offer(&mut w, 3, 163);
    use_offer(&mut w, 3, 164);
    assert_eq!((w.roots_frame(3)[11], w.inventory[4]), (60, 1));
    walk(&mut w, center);
    assert_eq!(&w.roots_frame(98)[3..5], &[center, y]);
    assert_eq!(w.roots_frame(119)[24] & 1, 1);
    assert_eq!(w.roots_frame(119)[2] & 1, 0);
    hike::build(&mut w, center + 2 * hand, y - 4, TILE_LUMEN);
    assert_eq!(w.inventory[4], 0);
    assert_eq!(w.roots_frame(119)[2] & 1, 1);
    walk(&mut w, center + 2 * hand);
    fell(&mut w, center + 3 * hand);
    w
}

#[test]
fn both_coasts_pay_only_for_the_lit_final_pile_and_replant_a_living_root() {
    for (seed, x, y, hand, tick, boards) in [
        (21, -22, -9, 1, 960, 11),
        (29, 163, 2, -1, 1489, 11),
        (54, -45, 6, 1, 988, 13), // ancient Moon fir
        (1278849332, 149, 6, 1, 1149, 11),
    ] {
        let w = approach(seed, x, y, hand);
        let root = x + 3 * hand;
        let post = x + 2 * hand;
        let pile = w.roots_frame(1);
        assert_eq!(w.clock_ticks, tick);
        assert_eq!((pile[18], pile[25], pile[27]), (13, 1, boards));
        assert!(w.moonfir_lit((x - 3 * hand, y)));
        assert!(!w.moonfir_lit((post, y)));
        assert!(!w.moonfir_lit((root, y - 1)));

        // Same fallen trunk. Reclaim its light before the final pickup.
        let mut dark = hike::reopen(&w);
        let old = dark.roots_frame(1)[1] as u32;
        hike::pick(&mut dark, post, y - 4);
        assert_eq!(dark.inventory[4], 1);
        assert_eq!(dark.roots_frame(119)[2] & 1, 0);
        assert!(!dark.roots_use(dark.world_session_id, old, 125));
        let mut relit = hike::reopen(&dark);
        collect(&mut dark, false);
        assert_eq!(hike::reopen(&dark).roots_frame(1)[25], 2);
        wait(&mut relit, 1);
        hike::build(&mut relit, post, y - 4, TILE_LUMEN);
        let mut relit = hike::reopen(&relit);
        collect(&mut relit, true);
        assert_eq!(hike::reopen(&relit).roots_frame(1)[25], 3);

        // Mirror Android on 21: cold entry with the pile, and again
        // after planting. The other walks commit while the meadow is live.
        let mut w = if seed == 21 { hike::reopen(&w) } else { w };
        collect(&mut w, true);
        let planting = w.irrigation_page();
        assert_eq!(&planting[2..5], &[root, y, 13]);
        assert!((1..=3060).contains(&planting[6]));
        use_offer(&mut w, 1, 126);
        let mut w = hike::reopen(&w);
        let planted = w.roots_frame(1);
        assert_eq!(&planted[15..19], &[root, y, 1, 13]);
        assert_eq!(planted[25], 2);
        if seed == 21 {
            assert_eq!(planted[8], 24);
        }
        // Preserve the committed deadline. Growth is sampled every 30 ticks.
        let pulse = (tick + i64::from(planting[6]) + 29) / 30 * 30;
        let remaining = pulse - w.clock_ticks;
        wait(&mut w, remaining as i32 - 1);
        assert_eq!(w.roots_frame(1)[17], 1);
        wait(&mut w, 1);
        let mature = w.roots_frame(1);
        assert_eq!(&mature[15..19], &[root, y, 2, 13]);
        assert_eq!((mature[8], mature[25]), (planted[8], 2));
        assert!(mature[3..7].contains(&124));
    }
}

#[test]
fn split_piles_do_not_pay_seeds_twice_or_overflow_the_seed_pouch() {
    let w = approach(21, -22, -9, 1);
    // Isolate stock limits on a copy of the already-earned eleven logs.
    // GRV1 byte 7 is the pouch count, decoded through its own checked codec.
    for seeds in [1u8, 98, 99] {
        let mut split = hike::reopen(&w);
        let mut record = split.roots.grove.encode();
        record[7] = seeds;
        split.roots.grove = crate::grove::Grove::decode(&record).unwrap();
        split.roots.timber = 998;
        use_offer(&mut split, 1, 125);
        let mut split = hike::reopen(&split);
        let half = split.roots_frame(1);
        assert_eq!((half[8], half[25], half[27]), (999, i32::from(seeds), 10));
        assert!(!half[3..7].contains(&125));
        split.roots.timber = 989;
        use_offer(&mut split, 1, 125);
        let paid = hike::reopen(&split).roots_frame(1);
        assert_eq!((paid[8], paid[25]), (999, (i32::from(seeds) + 2).min(99)));
        assert!(!paid[3..7].contains(&125));
    }
}

#[test]
fn nightjar_replanted_lodge_catches_a_second_jump_on_either_coast() {
    for (seed, x, y, hand) in [(21, -22, -9, 1), (29, 163, 2, -1), (54, -45, 6, 1)] {
        let mut w = approach(seed, x, y, hand);
        assert_eq!(w.roots_frame(125), [0; 28]);
        collect(&mut w, true);
        assert_eq!(w.roots_frame(125), [0; 28]);
        use_offer(&mut w, 1, 126);
        w = hike::reopen(&w);
        let perched = w.roots_frame(125);
        assert_eq!(perched[0], 0x4e4a5231);
        assert!(matches!(perched[1], 2 | 3));
        assert_eq!(&perched[2..4], &[(x + 2 * hand) * 64 + 32, (y - 4) * 64]);
        let mut dark = hike::reopen(&w);
        hike::pick(&mut dark, x + 2 * hand, y - 4);
        assert_eq!(dark.roots_frame(125), [0; 28]);

        walk(&mut w, x);
        let mut ordinary = hike::reopen(&w);
        for _ in 0..15 {
            w.step_tick(0., true);
            ordinary.step_tick(0., true);
            assert!(!w.gliding);
        }
        w.step_tick(0., false);
        ordinary.step_tick(0., true);
        assert_eq!(w.roots_frame(125)[6], 1);
        for i in 0..19 {
            w.step_tick(0., i == 0);
            ordinary.step_tick(0., true);
            assert!(w.gliding && w.vy <= 0.043);
        }
        assert!(ordinary.is_grounded() && !ordinary.gliding);
        assert_eq!(w.roots_frame(125)[6], 2);
        assert!(w.y < ordinary.y - 1.4);
        let mut resumed = hike::reopen(&w);
        assert!(!resumed.gliding);
        assert_eq!(resumed.roots_frame(125)[6], 1);
        resumed.step_tick(0., true);
        assert!(resumed.gliding);
        w.step_tick(0., true);
        assert!(!w.gliding && w.vy > 0.043);
        assert_eq!(w.roots_frame(125)[1], 4);
        let x0 = resumed.x;
        resumed.step_tick(-1., false);
        assert!(resumed.x < x0 && resumed.gliding);
        assert_eq!(resumed.roots_frame(125)[4], -1);
        resumed.step_tick(1., false);
        assert_eq!(resumed.roots_frame(125)[4], 1);
        hike::settle(&mut resumed);
        assert!(!resumed.gliding);
        assert_eq!(resumed.inventory, ordinary.inventory);
        assert_eq!(resumed.roots_frame(1)[25], ordinary.roots_frame(1)[25]);
    }
}

#[test]
fn nightjar_loses_the_wind_to_a_mount_grapple_dive_or_missing_lamp() {
    let mut w = approach(21, -22, -9, 1);
    collect(&mut w, true);
    use_offer(&mut w, 1, 126);
    walk(&mut w, -22);
    w.step_tick(0., true);
    wait(&mut w, 13);
    w.step_tick(0., true);
    assert!(w.gliding);
    w.step_tick(0., false);
    w.wild.action.riding = true;
    assert_eq!(w.roots_frame(125), [0; 28]);
    w.nightjar_step(false, 0., false);
    assert!(!w.gliding);
    w.wild.action.riding = false;
    w.wild.action.anchor = Some((-20, -13));
    w.nightjar_step(true, 0., false);
    assert!(!w.gliding);
    w.wild.action.anchor = None;
    w.nightjar_step(true, 0., false);
    assert!(w.gliding);
    assert!(w.queue_down());
    w.step_tick(0., false);
    assert!(!w.gliding);
    wait(&mut w, 1);
    w.step_tick(0., true);
    assert!(w.gliding);
    w.edits.remove(&(-20, -13));
    w.step_tick(0., false);
    assert!(!w.gliding);
    assert_eq!(w.roots_frame(125), [0; 28]);
}

#[test]
fn cloudbreak_crosses_the_living_face_on_both_coasts() {
    for (seed, center, y, hand, col, floor, side, rise) in [
        (21, -22, -9, 1, -64, -16, -1, 4),
        (29, 163, 2, -1, 319, -11, 1, 5),
        (54, -45, 6, 1, -128, -8, -1, 3),
    ] {
        let mut w = approach(seed, center, y, hand);
        collect(&mut w, true);
        use_offer(&mut w, 1, 126);
        let mut w = hike::reopen(&w);
        hike::walk(&mut w, col);
        assert_eq!(hike::floor(&w), floor);
        let p = w.roots_frame(125);
        assert_eq!(&p[7..11], &[col, floor, side, 0], "seed {seed} {p:?}");
        assert_eq!(p[1], 5);
        assert_eq!(p[19], 0);
        let mut roof = w.clone();
        roof.edits.insert((col, floor - 3), crate::vesper_world::TILE_STONE);
        assert_eq!(roof.roots_frame(125)[9], 0);
        let mut mined = w.clone();
        mined.edits.insert((col, floor), crate::vesper_world::TILE_AIR);
        assert_eq!(mined.roots_frame(125)[9], 0);
        let mut ordinary = w.clone();
        ordinary.step_tick(0., true);
        wait(&mut ordinary, 35);
        assert!(ordinary.is_grounded() && hike::floor(&ordinary) == floor);

        w.step_tick(0., true);
        wait(&mut w, 10);
        w.step_tick(0., true);
        assert!(w.gliding && w.roots_frame(125)[10] == 1);
        assert_eq!(w.roots_frame(125)[19], 0);
        let mut folded = w.clone();
        folded.step_tick(0., false);
        folded.step_tick(0., true);
        assert!(!folded.gliding && folded.roots_frame(125)[10] == 0);
        hike::settle(&mut folded);
        assert_eq!(hike::floor(&folded), floor);
        let crest = f64::from(floor-rise);
        for _ in 0..80 {
            if w.y + 0.72 < crest - 0.12 {break;}
            w.step_tick(0., false);
        }
        assert!(w.y + 0.72 < crest);
        assert_eq!(w.roots_frame(125)[19], side);
        let mut blocked = w.clone();
        blocked.edits.insert((col + side, floor - rise - 1), crate::vesper_world::TILE_STONE);
        assert_eq!(blocked.roots_frame(125)[19], 0);
        let mut resumed = hike::reopen(&w);
        assert_eq!(resumed.roots_frame(125)[19], 0);
        assert!(!resumed.gliding);
        resumed.step_tick(0., false);
        resumed.step_tick(0., true);
        assert!(resumed.gliding);
        for _ in 0..10 {
            w.step_tick(f64::from(side), false);
        }
        hike::settle(&mut w);
        assert_eq!((w.x.floor() as i32, hike::floor(&w)), (col+side,floor-rise));
        assert_eq!(w.inventory, ordinary.inventory);
        println!("CLOUDBREAK {seed} {col} {floor} {side} {rise} tick {}",w.clock_ticks);
    }
}

#[test]
fn swoop_uses_one_real_down_edge_per_flight_and_only_staggers_the_lead() {
    use crate::ecosystem::{EcologyState, SpeciesRole};
    let mut w = approach(21, -22, -9, 1);
    collect(&mut w, true);
    use_offer(&mut w, 1, 126);
    walk(&mut w, -22);
    let mut kit = [0_u8; 20];
    kit[..4].copy_from_slice(b"KIT1");
    kit[8] = 1;
    kit[12] = 1;
    w.roots.kit = crate::kit::Kit::read(&kit).unwrap();
    w.step_tick(0., true);
    wait(&mut w, 16);
    w.step_tick(0., true);
    assert!(w.gliding);
    wait(&mut w, 2);
    let mut folded = w.clone();
    folded.step_tick(0., true);
    assert!(!folded.gliding && folded.swoop.remaining == 0);
    let mut dark = w.clone();
    dark.edits.remove(&(-20, -13));
    assert!(dark.queue_down());
    dark.step_tick(0., false);
    assert!(!dark.gliding && dark.swoop.remaining == 0);
    assert!(w.queue_down());
    w.step_tick(0., false);
    assert!(!w.gliding);
    assert_eq!(&w.roots_frame(125)[11..13], &[1,0]);
    let mut airborne = hike::reopen(&w);
    assert_eq!(airborne.swoop.remaining, 0);
    assert!(airborne.swoop.spent);
    airborne.step_tick(0., true);
    assert!(airborne.gliding);
    assert!(airborne.queue_down());
    airborne.step_tick(0., false);
    assert!(!airborne.gliding && airborne.swoop.remaining == 0);
    hike::settle(&mut airborne);
    assert!(!airborne.swoop.spent);
    assert!(!hike::reopen(&airborne).swoop.spent);
    let mut unarmed = w.clone();
    unarmed.roots.kit = Default::default();
    assert!(unarmed.field_attack(0, 1, false));
    assert_eq!(unarmed.swoop.remaining, 0);
    let mut miss = w.clone();
    assert!(miss.field_attack(0, -1, false));
    assert_eq!(miss.swoop.remaining, 0);
    assert!(!miss.field_attack(0, 1, false));
    miss.step_tick(0., true);
    assert!(miss.gliding);
    assert!(miss.queue_down());
    miss.step_tick(0., false);
    assert!(!miss.gliding && miss.swoop.remaining == 0);
    hike::settle(&mut miss);
    assert!(!miss.swoop.spent);
    // Wake an ordinary local pair, then pin their positions and wind-up
    // for a reproducible comparison against the same strike without Down.
    let mut baseline = None;
    for case in ["ordinary", "prey", "committed", "swoop"] {
        let mut g = w.clone();
        if case=="ordinary" { g.swoop = Default::default(); }
        g.wake_test_patrol();
        let e = &mut g.leviathan.get_mut().unwrap().ecosystem;
        assert_eq!(e.entity_count(), 2);
        for i in 0..2 {
            e.x[i] = g.x as f32 + i as f32 * 0.4;
            e.y[i] = g.y as f32 + 1.5;
            e.state[i] = EcologyState::Telegraph;
            e.state_ticks[i] = if i == 0 { 1 } else { 23 };
        }
        if case=="prey" { e.role[0] = SpeciesRole::Prey; }
        if case=="committed" { e.state[0] = EcologyState::Recover; e.state_ticks[0] = 7; }
        let mask = match case { "ordinary" => 0, "swoop" => 3, _ => 2 };
        assert_eq!(g.roots_frame(125)[16], mask);
        if case == "swoop" {
            assert_eq!(&g.roots_frame(125)[17..19], &[1, 18]);
            let (x, y) = (g.x.floor() as i32, (g.y + 1.0).floor() as i32);
            let old = g.edits.insert((x, y), crate::vesper_world::TILE_STONE);
            assert_eq!(g.roots_frame(125)[16] & 1, 0);
            g.edits.remove(&(x, y));
            if let Some(tile) = old { g.edits.insert((x, y), tile); }
            let e = &mut g.leviathan.get_mut().unwrap().ecosystem;
            e.x[0] += 12.;
            assert_eq!(g.roots_frame(125)[16], 2);
            g.leviathan.get_mut().unwrap().ecosystem.x[0] = g.x as f32;
        }
        assert!(g.field_attack(0, 1, false));
        assert!(!g.field_attack(0, 1, false));
        let e = &g.leviathan.get().unwrap().ecosystem;
        assert!(e.hp[0] < 40. && e.hp[0] > 0.);
        assert!(e.hp[1] < 40. && e.state[1] == EcologyState::Telegraph);
        let health = (e.hp[0], e.hp[1]);
        if let Some(hp) = baseline {assert_eq!(hp,health);} else {baseline=Some(health);}
        if case=="swoop" {
            assert_eq!(e.state[0], EcologyState::Recover);
            assert_eq!((e.state_ticks[0], e.attack_cooldown[0]), (20,55));
            assert_eq!(&g.roots_frame(125)[11..13], &[2,0]);
            g.step_tick(0.,true);
            assert!(g.gliding);
            let page=g.roots_frame(125);
            assert_eq!((page[6],page[11],page[12]),(2,2,1));
        } else {
            assert_eq!(g.swoop.remaining, 0);
            if case=="committed" { assert_eq!(e.state_ticks[0], 7); }
            else { assert_eq!(e.state[0], EcologyState::Telegraph); }
        }
        assert_eq!(g.inventory, w.inventory);
    }
}

#[test]
fn swoop_on_the_open_road_uses_a_crafted_spear() {
    use crate::{ecosystem::EcologyState, runtime::EidolithRuntime};
    let mut w = approach(21, -22, -9, 1);
    collect(&mut w, true);
    use_offer(&mut w, 1, 126);
    walk(&mut w, -51);
    hike::pick(&mut w, -51, -14);
    assert_eq!(w.inventory[3], 1);
    use_offer(&mut w, 5, 212);
    use_offer(&mut w, 5, 213);
    assert_eq!((w.inventory[3], w.roots_frame(5)[21]), (0, 1));
    for x in -50..=-48 {
        walk(&mut w, x);
    }
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let sid = g.vesper_decode(&w.encode_save()).unwrap();
    let strike = |g: &mut EidolithRuntime, aim| {
        let revision = g.vesper().wild_frame()[10] as u32;
        g.road_use(sid, revision, 258, aim)
    };
    // Wake the local patrol with a miss, run east twelve ticks, and
    // glide. No substitutions for either the hunters or their clocks.
    assert!(strike(&mut g, 65536 - 95));
    for i in 0..19 {
        g.vesper_step_tick(if i < 12 { 1. } else { 0. }, i == 0 || i == 17);
    }
    let t = g.vesper().clock_ticks as u32;
    assert!(g.road_use(sid, t, 264, 1));
    g.vesper_step_tick(0., false);
    assert_eq!(g.vesper().roots_frame(125)[11], 1);
    assert_eq!(g.vesper().roots_frame(125)[16] & 1, 1);
    let mut before = [0; 640];
    g.vesper().read_leviathan_frame(&mut before);
    let j = (8 + before[1]*6 + before[2]*3) as usize;
    assert!(before[3] > 0);
    assert_eq!(before[j] >> 16, EcologyState::Telegraph as i32);
    let aim = (94 << 16) | 12;
    assert!(strike(&mut g, aim));
    let mut after = [0; 640];
    g.vesper().read_leviathan_frame(&mut after);
    assert_eq!(after[j] >> 16, EcologyState::Recover as i32);
    assert_eq!(g.vesper().roots_frame(125)[11], 2);
    assert!(!strike(&mut g, aim));
    assert_eq!(w.inventory, g.vesper().inventory);
    assert_eq!(hike::reopen(g.vesper()).roots_frame(5)[21], 1);
}

#[test]
fn kilnwing_is_paid_for_reclaimable_and_needs_a_clear_landing() {
    use crate::vesper_world::{RECIPE_PRESS_STONE, TILE_STONE};
    let mut w = approach(21, -22, -9, 1);
    collect(&mut w, true);
    use_offer(&mut w, 1, 126);
    walk(&mut w, 45);
    for verb in [163, 164, 165, 165, 165, 165] {
        use_offer(&mut w, 3, verb);
    }
    assert!(w.craft(RECIPE_PRESS_STONE, 4));
    assert_eq!((w.inventory[3], w.inventory[4]), (4, 1));
    let mut w = hike::reopen(&w);
    for side in [-1, 1] {
        let col = (37..=53).find(|&x| {
            let g = w.surface(x);
            [x - 1, x + 1].into_iter().all(|i| w.surface(i) == g)
                && (x - 1..=x + 1).all(|i| !w.flowing(i, g - 1))
        }).expect("level bench");
        let ground = w.surface(col);
        let face = col + side;
        walk(&mut w, col - side);
        let mut g = hike::reopen(&w);
        g.step_tick(0., false);
        hike::build(&mut g, col, ground - 1, TILE_LUMEN);
        walk(&mut g, col);
        for i in 1..=4 {
            assert_eq!(g.roots_frame(125)[20], 0);
            g.step_tick(0., false);
            hike::build(&mut g, face, ground - i, TILE_STONE);
        }
        assert_eq!((g.inventory[3], g.inventory[4]), (0, 0));
        let mut g = hike::reopen(&g);
        let p = g.roots_frame(125);
        assert_eq!((p[7], p[8], p[9], p[20]), (col, ground - 1, side, 1));
        let mut broken = hike::reopen(&g);
        hike::pick(&mut broken, face, ground - 2);
        assert_eq!((broken.roots_frame(125)[20], broken.inventory[3]), (0, 1));
        broken.step_tick(0., false);
        hike::build(&mut broken, face, ground - 2, TILE_STONE);
        assert_eq!(broken.roots_frame(125)[20], 1);
        let mut sealed = hike::reopen(&g);
        sealed.edits.insert((col, ground - 5), TILE_STONE);
        assert_eq!(sealed.roots_frame(125)[20], 0);
        // Fault fixtures branch from the paid construction. Moving a
        // foundation, using a mixed wall or losing Moonfir stops the lift.
        for (x, y, tile) in [
            (face, ground, 0),
            (col, ground, 0),
            (face, ground - 2, TILE_LUMEN),
            (face, ground - 5, TILE_LUMEN),
            (-20, -13, 0),
        ] {
            let mut invalid = g.clone();
            invalid.edits.insert((x, y), tile);
            assert_eq!(invalid.roots_frame(125)[20], 0);
        }
        let mut tall = g.clone();
        for blocks in 5..=7 {
            tall.edits.insert((face, ground - blocks), TILE_STONE);
            assert_eq!(tall.roots_frame(125)[20], i32::from(blocks <= 6));
            if blocks <= 6 {
                let mut pair = tall.clone();
                for i in 1..=4 {
                    pair.edits.insert((col - side, ground - i), TILE_STONE);
                }
                assert_eq!(pair.roots_frame(125)[9], side);
                pair.step_tick(0., true);
                wait(&mut pair, 10);
                pair.step_tick(0., true);
                for _ in 0..80 {
                    if pair.roots_frame(125)[19] == side {
                        break;
                    }
                    pair.step_tick(0., false);
                }
                assert_eq!(pair.roots_frame(125)[19], side);
                for _ in 0..10 {
                    pair.step_tick(f64::from(side), false);
                }
                hike::settle(&mut pair);
                assert_eq!(hike::floor(&pair), ground - blocks);
            }
        }
        let mut mined = hike::reopen(&g);
        hike::pick(&mut mined, col, ground - 1);
        assert_eq!((mined.roots_frame(125)[20], mined.inventory[4]), (0, 1));
        g.step_tick(0., true);
        wait(&mut g, 10);
        g.step_tick(0., true);
        assert!(g.gliding && g.roots_frame(125)[10] == 1);
        for _ in 0..80 {
            if g.roots_frame(125)[19] == side {
                break;
            }
            g.step_tick(0., false);
        }
        assert_eq!(g.roots_frame(125)[19], side);
        for _ in 0..10 {
            g.step_tick(f64::from(side), false);
        }
        hike::settle(&mut g);
        assert_eq!((g.x.floor() as i32, hike::floor(&g)), (face, ground - 4));
        assert_eq!(hike::reopen(&g).inventory, g.inventory);
        println!("KILNWING 21 {col} {ground} {face} {side}");
    }
}
