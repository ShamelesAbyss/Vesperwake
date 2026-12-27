// SPDX-License-Identifier: Apache-2.0
//! Default Unified Tiny worlds. Walk from spawn, take timber, open a
//! catchment with the held tool, cut a notch and plant using one seed.
use eidolith::{
    genesis::Size, runtime::EidolithRuntime as Game, vesper_world::*, worldforge::WorldKey,
};

fn open(bytes: &[u8]) -> Game {
    let mut game = Game::new(Default::default()).unwrap();
    game.vesper_decode(bytes).unwrap();
    assert_eq!(game.vesper_encode(), bytes);
    game
}

fn wait(g: &mut Game, ticks: i64) {
    for _ in 0..ticks {
        g.vesper_step_tick(0., false);
    }
}

fn walk(g: &mut Game, x: i32) {
    let mut stuck = 0;
    let target = f64::from(x) + 0.5;
    for _ in 0..780 {
        let w = g.vesper();
        let before = w.x;
        let dx = target - before;
        if dx.abs() < 0.03 && w.is_grounded() {
            return;
        }
        g.vesper_step_tick((dx / 0.11).clamp(-1., 1.), stuck > 3 && w.is_grounded());
        if g.vesper().x == before {
            stuck += 1;
        } else {
            stuck = 0;
        }
    }
    panic!("stuck at {} en route to {target}", g.vesper().x);
}

fn grove(g: &mut Game, verb: i32) {
    let p = g.presentation_page(1);
    assert!(p[3..7].contains(&verb), "verb {verb} missing in {p:?}");
    let sid = g.vesper().world_session_id;
    assert!(g.road_use(sid, p[1] as u32, verb, 0));
    assert!(!g.road_use(sid, p[1] as u32, verb, 0));
}

fn cut(g: &mut Game, x: i32, y: i32) {
    for _ in 0..32 {
        g.vesper_step_tick(0., false);
        let w = g.vesper();
        match g.vesper_work_mine(w.world_session_id, w.clock_ticks as u64, x, y) {
            MINE_MINED => return,
            MINE_WORKING => (),
            code => panic!("mining ({x},{y}) returned {code}"),
        }
    }
    panic!("cut timed out");
}

#[derive(Clone, Copy)]
struct Bank {
    seed: i64,
    x: i32,
    y: i32,
    side: i32,
}

impl Bank {
    fn harvest(self) -> Game {
        let key = WorldKey {
            id: [86; 16],
            seed: self.seed,
            size: Size::Tiny,
        };
        let w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
        let mut g = open(&w.encode_save());
        wait(&mut g, 30);
        for v in 120..=123 {
            grove(&mut g, v);
        }
        walk(&mut g, self.x - self.side);
        let p = g.presentation_page(1);
        assert_eq!((p[15], p[16]), (self.x, self.y));
        for _ in 0..p[19] {
            grove(&mut g, 124);
            wait(&mut g, 15);
        }
        wait(&mut g, 30);
        grove(&mut g, 125);
        assert_eq!(g.presentation_page(1)[25], 1);
        g
    }

    fn stage(self, g: &Game) -> i32 {
        let t = g.vesper().trees_frame(self.side);
        assert_eq!((t[0], t[1]), (self.x, self.y));
        t[2]
    }

    fn check_volume(self, g: &Game, depth: u16, volume: u32, above: u16) {
        let w = g.vesper();
        let source = self.x + 2 * self.side;
        let mut mass = 0;
        for x in source - 8..=source + 8 {
            for y in self.y - 4..=self.y + 13 {
                mass += u32::from(w.pool_depth(x, y).unwrap());
            }
        }
        assert_eq!(mass, volume);
        assert_eq!(w.pool_depth(self.x + self.side, self.y), Some(depth));
        assert_eq!(w.pool_depth(self.x, self.y - 1), Some(above));
        let mut draw = [0; 2];
        assert_eq!(
            g.vesper_sample_lit(self.x + self.side, self.y, 1, 1, &mut draw),
            1
        );
        assert_eq!(draw[0] == 8, depth > 0);
    }

    fn check_rate(self, g: &Game, mode: i32) -> i64 {
        assert!(!g.vesper().weather_is_rain(self.x));
        let p = g.presentation_page(107);
        assert_eq!(&p[..4], &[0x49524731, mode, self.x, self.y]);
        assert_eq!(p[6], if mode == 1 { p[5] * 3 / 4 } else { p[5] });
        i64::from(p[6])
    }

    fn check_plant(self, mut g: Game, wet: bool) {
        let delay = self.check_rate(&g, i32::from(wet));
        let due = (g.vesper().clock_ticks + delay + 29) / 30 * 30;
        grove(&mut g, 126);
        assert_eq!(self.stage(&g), 1);
        assert_eq!(g.presentation_page(1)[25], 0);
        if wet {
            // Drain after planting. The accepted deadline is fixed.
            cut(&mut g, self.x + self.side, self.y + 1);
        }
        wait(&mut g, 12);
        let mut cold = open(&g.vesper_encode());
        let remaining = due - cold.vesper().clock_ticks;
        wait(&mut cold, remaining - 1);
        assert_eq!(self.stage(&cold), 1);
        wait(&mut cold, 1);
        assert_eq!(self.stage(&cold), 2);
        self.check_volume(&cold, 0, 2000, 0);
        eprintln!(
            "seed={} fresh={} delay={delay} mature={due}",
            self.seed, wet
        );
    }

    fn exercise(self) {
        let mut g = self.harvest();
        let notch = self.x + self.side;
        cut(&mut g, self.x + 2 * self.side, self.y + 1);
        wait(&mut g, 90);
        self.check_volume(&g, 0, 2000, 0);
        let dry = self.check_rate(&g, 0);
        cut(&mut g, notch, self.y);
        wait(&mut g, 12);
        let mut resumed = open(&g.vesper_encode());
        wait(&mut g, 120);
        wait(&mut resumed, 120);
        assert_eq!(resumed.vesper_encode(), g.vesper_encode());
        self.check_volume(&g, 332, 2000, 0);
        assert_eq!(g.vesper().pool_depth(notch, self.y - 1), Some(0));
        assert_eq!(self.check_rate(&g, 1), dry * 3 / 4);
        cut(&mut resumed, notch, self.y + 1);
        wait(&mut resumed, 150);
        self.check_volume(&resumed, 0, 2000, 0);
        assert_eq!(self.check_rate(&resumed, 0), dry);
        self.check_plant(g, true);
        self.check_plant(resumed, false);
    }
}

#[test]
fn keep_a_channel_open_while_away_then_return_to_take_the_taller_tree_once() {
    let bank = Bank {
        seed: 541,
        x: 36,
        y: -17,
        side: -1,
    };
    let mut g = bank.harvest();
    let boards = g.vesper().roots.timber;
    cut(&mut g, 34, -16);
    wait(&mut g, 90);
    cut(&mut g, 35, -17);
    wait(&mut g, 132);
    bank.check_volume(&g, 332, 2000, 0);
    let delay = bank.check_rate(&g, 1);
    assert_eq!(delay, 2025);
    let due = (g.vesper().clock_ticks + delay + 29) / 30 * 30;
    assert_eq!(due, 2700);
    grove(&mut g, 126);
    let mut local = open(&g.vesper_encode());
    walk(&mut g, 69);
    let remaining = due - g.vesper().clock_ticks;
    wait(&mut g, remaining - 1);
    assert_eq!(&g.vesper().trees_frame(-33)[..3], &[36, -17, 1]);
    assert_eq!(g.vesper().arbor_reading(), [1, 1, 0, 0]);
    let mut reopened = open(&g.vesper_encode());
    assert_eq!(reopened.vesper().arbor_reading(), [0, 1, 0, 0]);
    wait(&mut g, 1);
    wait(&mut reopened, 1);
    assert_eq!(g.vesper_encode(), reopened.vesper_encode());
    let remaining = due - local.vesper().clock_ticks;
    wait(&mut local, remaining);
    assert_eq!(bank.stage(&local), 3);
    assert_eq!(&g.vesper().trees_frame(-33)[..3], &[36, -17, 3]);
    assert_eq!(g.vesper().arbor_reading(), [1, 0, 1, 1]);
    assert_eq!(g.vesper().arbor_reading(), local.vesper().arbor_reading());
    bank.check_volume(&g, 332, 2000, 0);
    assert_eq!(g.vesper().roots.timber, boards);
    assert_eq!(g.presentation_page(1)[25], 0);
    let mut back = open(&g.vesper_encode());
    walk(&mut back, 37);
    let p = back.presentation_page(1);
    assert_eq!(&p[15..20], &[36, -17, 3, 8, 5]);
    assert_eq!(p[27], 11);
    for _ in 0..p[19] {
        grove(&mut back, 124);
        wait(&mut back, 15);
    }
    wait(&mut back, 30);
    grove(&mut back, 125);
    let claimed = open(&back.vesper_encode());
    assert_eq!(claimed.vesper().roots.timber, boards + 11);
    assert_eq!(claimed.vesper().arbor_reading(), [0, 1, 0, 0]);
    let p = claimed.presentation_page(1);
    assert_eq!(p[25], 1);
    assert!(!p[3..7].contains(&125));
    eprintln!("Wickwillow seed 541 away x69, mature {due}, returned x37 harvested +11, one seed");
}

#[test]
fn both_banks_use_live_water_at_maturity() {
    for (seed, x, y, side) in [
        (-1314, 208, 1, -1),
        (1370, 195, -24, -1),
        (2203, -212, -11, 1),
    ] {
        let bank = Bank { seed, x, y, side };
        let mut g = bank.harvest();
        cut(&mut g, x + 2 * side, y + 1);
        wait(&mut g, 90);
        cut(&mut g, x + side, y);
        wait(&mut g, 132);
        let delay = bank.check_rate(&g, 1);
        let due = (g.vesper().clock_ticks + delay + 29) / 30 * 30;
        grove(&mut g, 126);
        let remaining = due - g.vesper().clock_ticks;
        wait(&mut g, remaining);
        bank.check_volume(&g, 332, 2000, 0);
        assert_eq!(bank.stage(&g), 3);
        let cold = open(&g.vesper_encode());
        assert_eq!(bank.stage(&cold), 3);
        assert_eq!(cold.vesper().arbor_reading(), [0, 0, 1, 1]);
    }
}

#[test]
fn a_watered_stump_gets_the_same_second_spring_near_and_far() {
    let bank = Bank {
        seed: 541,
        x: 36,
        y: -17,
        side: -1,
    };
    let mut g = bank.harvest();
    let first = (g.vesper().clock_ticks + 20 * 60 * 60 + 29) / 30 * 30;
    cut(&mut g, 34, -16);
    wait(&mut g, 90);
    cut(&mut g, 35, -17);
    wait(&mut g, 132);
    let mut local = g.vesper().clone();
    walk(&mut g, 69);
    let mut away = g.vesper().clone();
    // Skip only the idle wait to exercise the natural stump deadline
    // without a 20-minute replay. No planting, no withdrawal of a seed.
    for w in [&mut local, &mut away] {
        w.clock_ticks = first - 1;
        w.step_tick(0., false);
        assert_eq!(w.arbor_reading(), [1, 1, 0, 0]);
    }
    assert_eq!(local.roots.grove, away.roots.grove);
    for w in [&mut local, &mut away] {
        w.clock_ticks = first + 2040 - 1;
        w.step_tick(0., false);
        assert_eq!(w.arbor_reading(), [1, 0, 1, 1]);
        assert_eq!(w.roots.timber, g.vesper().roots.timber);
    }
    assert_eq!(local.roots.grove, away.roots.grove);
}

#[test]
fn a_shallow_residue_against_the_root_does_not_supply_a_new_cutting() {
    let bank = Bank {
        seed: -1240,
        x: -77,
        y: -8,
        side: -1,
    };
    let mut g = bank.harvest();
    cut(&mut g, -79, -7);
    wait(&mut g, 90);
    cut(&mut g, -78, -8);
    wait(&mut g, 330);
    bank.check_volume(&g, 498, 4000, 0);
    let fast = bank.check_rate(&g, 1);
    cut(&mut g, -78, -7);
    wait(&mut g, 330);
    bank.check_volume(&g, 248, 4000, 0);
    assert_eq!(bank.check_rate(&g, 0) * 3 / 4, fast);
    let due = (g.vesper().clock_ticks + bank.check_rate(&g, 0) + 29) / 30 * 30;
    grove(&mut g, 126);
    let remaining = due - g.vesper().clock_ticks;
    wait(&mut g, remaining);
    bank.check_volume(&g, 248, 4000, 0);
    assert_eq!(bank.stage(&g), 2);
}

#[test]
fn stone_facing_displaces_water_over_the_moss_without_granting_growth() {
    let bank = Bank {
        seed: 541,
        x: 36,
        y: -17,
        side: -1,
    };
    let mut g = bank.harvest();
    let floor = g.vesper().surface(38);
    for y in floor..floor + 3 {
        cut(&mut g, 38, y);
    }
    assert_eq!(g.vesper().inventory[TILE_STONE as usize], 1);
    cut(&mut g, 34, -16);
    wait(&mut g, 90);
    cut(&mut g, 35, -17);
    wait(&mut g, 180);
    bank.check_volume(&g, 332, 2000, 0);
    let sid = g.vesper().world_session_id;
    let id = g.vesper().clock_ticks as u64;
    assert_eq!(g.vesper_place(sid, id, 35, -17, TILE_EARTH), PLACE_OCCUPIED);
    bank.check_volume(&g, 332, 2000, 0);
    assert_eq!(
        g.vesper_place(sid, id + 1, 35, -17, TILE_STONE),
        PLACE_READY
    );
    assert_eq!(g.presentation_page(107)[1], 0); // no stale discount after an edit
    let mut cold = open(&g.vesper_encode());
    wait(&mut cold, 330);
    // Even a thin film over the root excludes it from the growing strip.
    bank.check_volume(&cold, 0, 2000, 4);
    assert_eq!(cold.vesper().pool_depth(35, -18), Some(2));
    bank.check_rate(&cold, 0);
}

#[test]
fn a_hand_cut_waterline_feeds_the_root_until_drained() {
    for (seed, x, y, side) in [
        (541, 36, -17, -1),
        (-1314, 208, 1, -1),
        (1370, 195, -24, -1),
        (2203, -212, -11, 1),
    ] {
        Bank { seed, x, y, side }.exercise();
    }
}
