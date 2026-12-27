// SPDX-License-Identifier: Apache-2.0
use crate::{
    cataclysm::{Blight, Boss, Difficulty, History},
    genesis::Size,
    vesper_world::*,
    wild::identity,
    worldforge::WorldKey,
};

const LAMPS: usize = TILE_LUMEN as usize;

fn landing(seed: i64) -> VesperWorld {
    let key = WorldKey {
        seed,
        size: Size::Tiny,
        id: [35; 16],
    };
    let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
    if seed == 142 {
        // The same birth choice as the Android Fatebound route on this seed.
        w.wild.history = Some(History::native(
            identity(key),
            Difficulty::Medium,
            Blight::Nullbloom,
        ));
    }
    VesperWorld::decode_save(&w.encode_save(), 1).unwrap()
}

fn floor(w: &VesperWorld) -> i32 {
    (w.y + 0.72).round() as i32
}

fn settle(w: &mut VesperWorld) {
    for _ in 0..120 {
        if w.is_grounded() {
            return;
        }
        w.step_tick(0., false);
    }
    panic!("no footing at {},{}", w.x, w.y);
}

fn pick(w: &mut VesperWorld, x: i32, y: i32) {
    let ticks = w.required_mining_ticks(w.tile(x, y));
    assert!(ticks > 0);
    for i in 1..=ticks {
        w.step_tick(0., false);
        let result = w.work_mine(w.world_session_id, w.clock_ticks as u64, x, y);
        assert_eq!(
            result,
            if i == ticks { MINE_MINED } else { MINE_WORKING },
            "held pick {x},{y}"
        );
    }
}

fn build(w: &mut VesperWorld, x: i32, y: i32, tile: u8) {
    let event = w.clock_ticks as u64;
    assert_eq!(w.place(w.world_session_id, event, x, y, tile), PLACE_READY);
}

fn climb(w: &mut VesperWorld, x: i32, target: i32) {
    let tile = [TILE_STONE, TILE_EARTH, TILE_MOSS]
        .into_iter()
        .find(|&t| w.inventory[t as usize] > 0)
        .unwrap();
    w.step_tick(0., false);
    w.step_tick(0., true);
    for _ in 0..15 {
        w.step_tick(0., false);
        if w.y + 0.72 < f64::from(target) {
            build(w, x, target, tile);
            settle(w);
            assert_eq!(floor(w), target);
            return;
        }
    }
    panic!("could not climb {x},{target}");
}

// Walk, jump, then cut enough headroom to lay a foothold on taller cliffs.
fn walk(w: &mut VesperWorld, x: i32) {
    let mut stuck = 0;
    for _ in 0..6000 {
        let dx = f64::from(x) + 0.5 - w.x;
        if dx.abs() < 0.05 {
            settle(w);
            return;
        }
        let old = w.x;
        w.step_tick((dx / 0.11).clamp(-1., 1.), stuck == 1 && w.is_grounded());
        if !w.is_grounded() {
            continue;
        }
        stuck = if w.x == old { stuck + 1 } else { 0 };
        if stuck == 4 {
            let col = w.x.floor() as i32;
            let y = floor(w);
            for up in [3, 4] {
                if w.tile(col, y - up) != TILE_AIR {
                    pick(w, col, y - up);
                }
            }
            if w.inventory[1..4] == [0; 3] {
                let next = col + dx.signum() as i32;
                let row = [y - 3, y - 2, y - 1, y - 4]
                    .into_iter()
                    .find(|&r| w.mineable_material(next, r) && w.drift_clear(next, r))
                    .unwrap();
                pick(w, next, row);
            }
            climb(w, col, y - 2);
            stuck = 0;
        }
    }
    panic!("stuck at {},{} heading to {x}", w.x, w.y);
}

fn descend(w: &mut VesperWorld, x: i32, slot: usize) {
    for _ in 0..128 {
        let way = w.roots_frame(98);
        if way[1] & (1 << slot) != 0 && floor(w) == way[4 + 2 * slot] {
            return;
        }
        pick(w, x, floor(w));
        settle(w);
    }
    panic!("did not reach site {slot}");
}

fn reopen(w: &VesperWorld) -> VesperWorld {
    let bytes = w.encode_save();
    let back = VesperWorld::decode_save(&bytes, w.world_session_id + 1).unwrap();
    assert_eq!(back.encode_save(), bytes);
    assert_eq!(back.roots_frame(119), w.roots_frame(119));
    back
}

#[test]
fn descend_on_foot_pay_walk_under_both_lamps_and_reclaim_after_reopening() {
    for (seed, x, y) in [(12, 267, 64), (142, 301, 76), (541, -165, 54)] {
        let mut w = landing(seed);
        for _ in 0..30 {
            w.step_tick(0., false);
        }
        if seed == 12 {
            // This bore crosses iron. Earn the copper pick at First Light Below.
            let seam = w.roots_frame(4)[21];
            walk(&mut w, seam);
            let lip = floor(&w);
            descend(&mut w, seam, 7);
            let depth = floor(&w);
            assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
            walk(&mut w, seam - 3);
            for (dx, dy) in [(-4, -1), (-4, -2), (-5, -1)] {
                pick(&mut w, seam + dx, depth + dy);
            }
            assert!(w.craft_mineral_tool(RECIPE_COPPER_PICK));
            walk(&mut w, seam);
            while floor(&w) > lip {
                let step = (floor(&w) - 2).max(lip);
                climb(&mut w, seam, step);
            }
        }
        walk(&mut w, x);
        let mouth = w.roots_frame(119);
        assert_eq!(mouth[6], x);
        assert!(mouth[7] < y);
        assert_eq!(mouth[24] & 2, 0);
        assert_eq!(&w.roots_frame(98)[5..7], &[0, 0]);
        descend(&mut w, x, 1);
        assert_eq!(&w.roots_frame(98)[5..7], &[x, y]);
        let stock = w.inventory[LAMPS];
        assert!(stock >= 2);
        let dark = w.roots_frame(119);
        assert_eq!(dark[24] & 2, 2);
        assert_eq!(dark[2] & 2, 0);
        assert_eq!(dark[7], mouth[7]);
        for side in [-2, 2] {
            assert!((1..=3).all(|up| w.tile(x + side, y - up) == TILE_AIR));
            w.step_tick(0., false);
            build(&mut w, x + side, y - 3, TILE_LUMEN);
            assert_eq!(w.roots_frame(119)[2] & 2, if side < 0 { 0 } else { 2 });
        }
        assert_eq!(w.inventory[LAMPS], stock - 2);
        if seed == 142 {
            let mut cells = [0; 30];
            assert_eq!(w.sample_lit_field(x - 2, y - 3, 5, 3, &mut cells), 15);
            assert_eq!(&cells[..5], &[TILE_LUMEN, 0, 0, 0, TILE_LUMEN]);
            assert_eq!(&cells[5..15], &[TILE_AIR; 10]);
        }
        for dx in [-2, 2, 0] {
            walk(&mut w, x + dx);
            assert_eq!(floor(&w), y);
        }
        w = reopen(&w);
        if seed == 142 {
            // Both lamps leave the seam, its paid Chime and the summon intact.
            // Compare the same injury with and without an active hunt.
            let mut rest = w.clone();
            rest.hearth_damage(42);
            let mut duel = rest.clone();
            let sid = duel.world_session_id;
            assert!(duel.wild_use(sid, duel.wild_frame()[10] as u32, 99));
            assert_eq!(duel.station(x, y), Some(Boss::HollowChoir));
            assert!(duel.wild_use(sid, duel.wild_frame()[10] as u32, 85));
            for _ in 0..120 {
                duel.step_tick(0., false);
                rest.step_tick(0., false);
            }
            assert!(duel.wild.hunt.is_some());
            assert_eq!(duel.roots.hearth.hp, 58);
            assert_eq!(rest.roots.hearth.hp, 59);
            rest = reopen(&rest);
            for _ in 0..240 {
                rest.step_tick(0., false);
            }
            assert_eq!(rest.roots.hearth.hp, 60);
            assert_eq!(rest.inventory, w.inventory);
        }
        for side in [-2, 2] {
            pick(&mut w, x + side, y - 3);
            assert_eq!(w.roots_frame(119)[2] & 2, 0);
            assert_eq!(w.inventory[LAMPS], stock - 1);
            w = reopen(&w);
            w.step_tick(0., false);
            build(&mut w, x + side, y - 3, TILE_LUMEN);
            assert_eq!(w.roots_frame(119)[2] & 2, 2);
        }
        for side in [-2, 2] {
            pick(&mut w, x + side, y - 3);
        }
        assert_eq!(w.inventory[LAMPS], stock);
        assert_eq!(reopen(&w).roots_frame(119), dark);
    }
}

#[test]
fn only_discovered_exact_pairs_and_quiet_grounded_visits_count() {
    // Isolated negative controls. The expedition above earns its whole pack.
    let mut w = landing(142);
    let (x, y) = (301, 76);
    w.x = f64::from(x) + 0.5;
    w.y = f64::from(y) - 0.72;
    w.clock_ticks = 120;
    w.hearth_damage(45);
    let no_rest = |w: &mut VesperWorld| {
        let hp = w.roots.hearth.hp;
        w.refuge_pulse();
        assert_eq!(w.roots.hearth.hp, hp);
    };
    assert_eq!(w.place(1, 1, x - 2, y - 3, TILE_LUMEN), PLACE_NO_STOCK);
    w.inventory[LAMPS] = 2;
    assert_eq!(w.place(1, 1, x - 2, y - 3, TILE_LUMEN), PLACE_READY);
    assert_eq!(w.place(1, 1, x + 2, y - 3, TILE_LUMEN), PLACE_OUT_OF_REACH);
    assert_eq!(w.inventory[LAMPS], 1);
    let mut wrong = w.clone();
    wrong.discover_sites();
    assert_eq!(wrong.place(1, 2, x + 2, y - 2, TILE_LUMEN), PLACE_READY);
    assert_eq!(wrong.roots_frame(119)[2] & 2, 0);
    no_rest(&mut wrong);

    assert_eq!(w.place(1, 2, x + 2, y - 3, TILE_LUMEN), PLACE_READY);
    assert_eq!(w.roots_frame(119)[2] & 2, 0);
    no_rest(&mut w);
    w.discover_sites();
    assert_eq!(w.roots_frame(119)[2] & 2, 2);
    w.refuge_pulse();
    assert_eq!(w.roots.hearth.hp, 56);
    let mut disturbed = w.clone();
    disturbed.wild.animals[0].awake = true;
    disturbed.wild.animals[0].alarm = disturbed.clock_ticks + 1;
    no_rest(&mut disturbed);
    let mut attack = w.clone();
    assert!(attack.field_attack(1, 0, false));
    no_rest(&mut attack);
    let mut patrol = w.clone();
    patrol
        .leviathan
        .ensure_mut()
        .seed_wild_habitat(patrol.x as f32, patrol.y as f32);
    assert!(patrol.leviathan_stats().1 > 0);
    no_rest(&mut patrol);
    let mut shot = w.clone();
    assert!(shot.leviathan.ensure_mut().spawn_player_projectile(
        shot.x as f32,
        shot.y as f32,
        0.,
        -1.,
        1
    ));
    no_rest(&mut shot);
    let mut bell = w.clone();
    bell.bell.view.site = Some(BellSite {
        x,
        y,
        lamp_x: x - 2,
    });
    no_rest(&mut bell);
    let mut away = w.clone();
    away.x += 1.;
    no_rest(&mut away);
    let mut jump = w.clone();
    jump.vy = -0.30;
    no_rest(&mut jump);
    let mut dark = w.clone();
    assert!(dark.mine(1, 3, x - 2, y - 3));
    no_rest(&mut dark);
    w.roots.hearth.hp = 0;
    no_rest(&mut w);
}
