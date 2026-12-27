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
fn home(seed: i64, blight: i32) -> VesperWorld {
    use eidolith::worldforge::world_plan::ReservationKind;
    let mut w = new_world(seed);
    let plan = w.world_plan().unwrap();
    let x = plan
        .reservation(ReservationKind::EarlyDiscovery)
        .unwrap()
        .anchor_x;
    let y = plan.spawn_y - plan.y_offset;
    let span = plan
        .reservation(ReservationKind::AqueductSpan)
        .unwrap()
        .anchor_x;
    walk(&mut w, x);
    println!("seed {seed} x {x} y {y} span {span}");
    assert_eq!(w.exposed_mineral_hint(x, y), 1);
    assert_ne!(w.wild_frame()[8], 80);
    for d in 0..=5 {
        mine(&mut w, x, y + d);
        land(&mut w);
    }
    mine(&mut w, x - 1, y + 5);
    mine(&mut w, x + 1, y + 5);
    println!("ore={} stock={:?}", w.flint, w.inventory);
    assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    assert_eq!(w.tool_tier, 1);
    if w.inventory[3] < 4 {
        assert!(w.craft(RECIPE_PRESS_STONE, 4 - w.inventory[3]));
    }
    play(&mut w, blight);
    idle(&mut w, 18);
    assert_ne!(w.wild_frame()[11], 1);
    play(&mut w, 83);
    walk(&mut w, span);
    assert_eq!(w.wild_frame()[11], 1);
    w
}
fn middle(w: &mut VesperWorld) -> Vec<i32> {
    let mut effects = vec![];
    for _ in 0..3000 {
        w.step_tick(0., false);
        let p = w.wild_frame();
        match p[14] {
            1 => {
                assert!(p[15] >= 60);
                idle(w, 48);
                effects.push(p[19]);
                play(w, if p[19] % 2 == 1 { 86 } else { 87 })
            }
            3 if p[8] == 88 => {
                idle(w, 36);
                play(w, 88)
            }
            4 => return effects,
            _ => (),
        }
    }
    panic!("fight timeout {:?} at {},{}", w.wild_frame(), w.x, w.y);
}
#[test]
fn regent_from_home() {
    for seed in [40101, 40202, 40303] {
        let mut w = home(seed, 81);
        play(&mut w, 85);
        let effects = middle(&mut w);
        assert_eq!(effects[..2], [1, 2]);
        let unclaimed = VesperWorld::decode_save(&w.encode_save(), SID).unwrap();
        assert_eq!(unclaimed.wild_frame()[23], 0);
        assert_eq!(unclaimed.wild_frame()[14], 0);
        let stone = w.inventory[3];
        assert_eq!(stone, 1);
        play(&mut w, 89);
        assert_eq!(w.inventory[3], stone - 1);
        let resumed = VesperWorld::decode_save(&w.encode_save(), SID).unwrap();
        let p = resumed.wild_frame();
        assert_eq!(p[23], 1);
        assert_eq!(p[12] & 1, 1);
        assert_eq!(resumed.tool_tier, 1);
    }
}
#[test]
fn deep_bell() {
    let mut w = home(40101, 82);
    for _ in 0..170 {
        let p = w.wild_frame();
        let x = w.x.floor() as i32;
        let y = (w.y + 0.72).round() as i32;
        if p[11] == 2 {
            idle(&mut w, 510);
            if w.wild_frame()[11] == 2 {
                break;
            }
            continue;
        }
        if p[26] == 84 {
            play(&mut w, 84)
        } else if p[8] == 80 {
            play(&mut w, 80)
        } else {
            mine(&mut w, x, y)
        }
        land(&mut w);
    }
    assert_eq!(w.wild_frame()[11], 2);
    let mut lit = w.clone();
    // Reveal a lumen in the wall, then set it in the Bell's alcove.
    mine(&mut lit, -14, 95);
    mine(&mut lit, -15, 95);
    assert_eq!(
        lit.place(SID, lit.clock_ticks as u64 + 1, -10, 96, TILE_LUMEN),
        PLACE_READY
    );
    play(&mut lit, 85);
    let lit_sequence = middle(&mut lit);
    assert_eq!(lit_sequence.len(), 3);
    play(&mut lit, 89);
    assert_eq!(lit.wild_frame()[9], 92);
    // Blind alternation fails to carry the echo across silence.
    let mut guess = w.clone();
    play(&mut guess, 85);
    let mut guard = 86;
    for _ in 0..4000 {
        guess.step_tick(0., false);
        let p = guess.wild_frame();
        match p[14] {
            1 => {
                play(&mut guess, guard);
                guard = 173 - guard;
            }
            3 if p[8] == 88 => play(&mut guess, 88),
            4 => panic!("blind win"),
            5 => break,
            _ => (),
        }
    }
    assert_eq!(guess.wild_frame()[14], 5);
    play(&mut guess, 91);
    assert_eq!(guess.inventory, w.inventory);
    play(&mut guess, 85);
    assert_eq!(middle(&mut guess), [3, 4, 4, 9]);
    play(&mut guess, 89);
    let mut reopened = VesperWorld::decode_save(&guess.encode_save(), SID).unwrap();
    play(&mut reopened, 92);
    play(&mut w, 83);
    idle(&mut reopened, 110);
    idle(&mut w, 110);
    assert!(reopened.y + 20. < w.y);
}
#[test]
fn retreat_and_claim_range() {
    let mut w = home(40101, 81);
    let stone = w.inventory[3];
    play(&mut w, 85);
    idle(&mut w, 60);
    play(&mut w, 90);
    assert_eq!(w.inventory[3], stone);
    play(&mut w, 85);
    middle(&mut w);
    let rev = w.wild_frame()[10] as u32;
    walk(&mut w, -8);
    assert!(!w.wild_use(SID, rev, 89));
    walk(&mut w, -14);
    assert_eq!(w.wild_frame()[8], 89);
    assert_eq!(
        w.place(SID, w.clock_ticks as u64, -13, 7, TILE_EARTH),
        PLACE_READY
    );
    assert_eq!(w.wild_frame()[8], 0);
    mine(&mut w, -13, 7);
    play(&mut w, 89);
    assert_eq!(w.wild_frame()[23], 1);
}

#[test]
fn aimed_regent_from_home_without_guard_or_strike_buttons() {
    use eidolith::runtime::EidolithRuntime;
    const AIM: i32 = 258;
    let pack = |dx: i32, dy: i32| (dx << 16) | (dy & 65535);
    for seed in [40101, 40202, 40303] {
        // Reach the intake by walking, mining, crafting and climbing. Resume
        // this exact world on the same runtime entry points the phone uses.
        let mut game = EidolithRuntime::new(Default::default()).unwrap();
        let sid = game.vesper_decode(&home(seed, 81).encode_save()).unwrap();
        let before = game.vesper().wild_frame();
        assert!(!game.road_use(sid, before[10] as u32, 260, 0));
        assert!(!game.road_use(sid, before[10] as u32, 259, pack(0, 100)));
        assert!(game.road_use(sid, before[10] as u32, 85, 0));
        let hunt = game.vesper().wild_frame();
        for direction in [-1, 1] {
            assert!(!game.road_use(sid, hunt[10] as u32, 267, direction));
            assert_eq!(game.vesper().wild_frame(), hunt);
        }
        let mut shots = 0;
        let mut dodges = 0;
        let mut claimed = false;
        for _ in 0..1200 {
            let p = game.vesper().wild_frame();
            let rev = p[10] as u32;
            if p[14] > 0 {
                assert_eq!(p[1], 0);
                assert_eq!(p[4], 180);
                assert_eq!(p[16], 3);
            }
            match p[14] {
                1 if p[5] & 1 != 0 => {
                    let side = (p[2] - p[21] * 16 - 8).signum();
                    let aim = pack(side * 90, -60);
                    assert!(!game.road_use(sid + 1, rev, AIM, aim));
                    assert!(!game.road_use(sid, rev, AIM, 0));
                    assert!(!game.road_use(sid, rev, AIM, pack(101 * side, -60)));
                    assert!(!game.road_use(sid, rev, AIM, pack(-90 * side, 60)));
                    assert!(game.road_use(sid, rev, AIM, aim), "seed {seed} {p:?}");
                    assert!(!game.road_use(sid, rev, AIM, aim));
                    let after = game.vesper().wild_frame();
                    assert_eq!(after[12], p[12] - 15);
                    assert_eq!(after[5] & 9, 8);
                    assert_eq!((after[5] >> 11) & 4095, p[12] - after[12]);
                    assert_eq!((after[5] >> 6) & 31, 24);
                    assert!(!game.road_use(sid, after[10] as u32, AIM, aim));
                    shots += 1;
                }
                3 if p[8] == 88 && game.vesper().is_grounded() => {
                    assert_ne!(p[5] & 2, 0);
                    assert!(game.road_use(sid, rev, AIM, pack(0, -100)));
                    assert_eq!(game.vesper().wild_frame()[12], (p[12] - 90).max(0));
                    dodges += 1;
                }
                4 => {
                    assert_eq!(p[8], 89);
                    assert!(!game.road_use(sid, rev, AIM, pack(0, -100)));
                    assert!(game.road_use(sid, rev, 89, 0));
                    claimed = true;
                    break;
                }
                _ => {}
            }
            game.vesper_step_tick(0., p[14] == 1 && p[15] == 12);
        }
        assert!(claimed);
        assert_eq!((shots, dodges), (2, 2));
        let rev = game.vesper().wild_frame()[10] as u32;
        let durable = game.vesper_encode();
        assert!(!game.road_use(sid + 1, rev, 260, 0));
        assert!(game.road_use(sid, rev, 260, 0));
        assert_eq!(game.presentation_page(96)[16], 1);
        assert!(!game.road_use(sid, game.vesper().wild_frame()[10] as u32, 267, 1));
        assert_eq!(game.vesper_encode(), durable);
        let mut reopened = EidolithRuntime::new(Default::default()).unwrap();
        reopened.vesper_decode(&game.vesper_encode()).unwrap();
        assert_eq!(reopened.presentation_page(96)[16], 0);
        assert_eq!(reopened.presentation_page(96)[23], 1);
        let p = reopened.vesper().wild_frame();
        assert_eq!((p[14], p[12] & 1, p[23]), (0, 1, 1));

        // Pause on each of the first three ticks of a real stag jump.
        // The mount is temporary, but the earned relic stays unlocked.
        game.vesper_step_tick(0., false);
        assert!(game.vesper().is_grounded());
        for tick in 0..4 {
            let (x, y, vy, clock, ..) = game.vesper_step_tick(0., tick == 0);
            assert_eq!(vy < -0.30, tick < 3);
            assert!(game.vesper().export_pose_valid());
            let bytes = game.vesper_encode();
            let live = game.vesper();
            assert_eq!((live.x, live.y, live.vy, live.clock_ticks), (x, y, vy, clock));
            reopened.vesper_decode(&bytes).unwrap();
            let saved = reopened.vesper();
            assert_eq!((saved.x, saved.y, saved.vy, saved.clock_ticks), (x, y, vy.max(-0.30), clock));
            assert_eq!(saved.inventory, live.inventory);
            assert_eq!(reopened.vesper_encode(), bytes);
            assert_eq!(reopened.presentation_page(96)[23], 1);
        }
    }
}

#[test]
fn a_wall_stops_aimed_attacks_and_survives_the_windup() {
    use eidolith::runtime::EidolithRuntime;
    let mut w = home(40101, 81);
    let x = w.x.floor() as i32 + 1;
    let floor = (w.y + 0.72).round() as i32;
    for y in [floor - 1, floor - 2] {
        idle(&mut w, 1);
        assert_eq!(
            w.place(SID, w.clock_ticks as u64, x, y, TILE_EARTH),
            PLACE_READY
        );
    }
    let mut game = EidolithRuntime::new(Default::default()).unwrap();
    let sid = game.vesper_decode(&w.encode_save()).unwrap();
    let rev = game.vesper().wild_frame()[10] as u32;
    assert!(game.road_use(sid, rev, 85, 0));
    for _ in 0..200 {
        game.vesper_step_tick(0., false);
        let p = game.vesper().wild_frame();
        if p[14] == 1 && p[5] & 1 != 0 {
            let aim = (90 << 16) | (-60 & 65535);
            assert!(!game.road_use(sid, p[10] as u32, 258, aim));
            assert_eq!(game.vesper().wild_frame(), p);
            // The throw leaves the hand but cannot fly through a built wall.
            assert!(game.road_use(sid, p[10] as u32, 263, aim));
            assert_eq!(game.presentation_page(96)[27] & 15, 1);
            for _ in 0..p[15] {
                game.vesper_step_tick(0., false);
            }
            assert_eq!(game.vesper().wild_frame()[16], 2);
            assert_eq!(game.vesper().wild_frame()[12], p[12]);
            assert_eq!(game.presentation_page(96)[27], 0);
            assert_eq!((game.vesper().wild_frame()[5] >> 24) & 7, 3);
            for y in [floor - 1, floor - 2] {
                assert_eq!(game.vesper().tile(x, y), TILE_EARTH);
            }
            return;
        }
    }
    panic!("Regent never exposed its first weak point");
}

#[test]
fn enraged_regent_keeps_the_gap_between_marks_safe() {
    let mut w = home(40202, 81);
    play(&mut w, 85);
    for _ in 0..1000 {
        w.step_tick(0., false);
        let p = w.wild_frame();
        match p[14] {
            1 if p[13] == 3 => {
                assert_eq!(p[7], p[20] + 2);
                for (offset, life) in [(p[7], 2), (p[7] - 1, 3)] {
                    let mut route = w.clone();
                    walk(&mut route, p[17] + offset);
                    let live = route.wild_frame();
                    assert_eq!((live[14], live[7], live[17]), (1, p[7], p[17]));
                    idle(&mut route, live[15]);
                    assert_eq!(route.wild_frame()[16], life);
                }
                return;
            }
            1 => play(&mut w, if p[19] % 2 == 1 { 86 } else { 87 }),
            3 if p[8] == 88 => play(&mut w, 88),
            _ => {}
        }
    }
    panic!("Regent never reached rage");
}

#[test]
fn spellflight_at_the_intake() {
    use eidolith::{kit::Kit, runtime::EidolithRuntime};
    for (weapon, kind) in [(1, 1), (14, 2), (2, 3), (2, 4), (26, 5)] {
        let mut w = home(40101, 81);
        let kit = *b"KIT1";
        let mut data = kit.to_vec();
        data.push(0);
        let hand = 1u32 << (weapon - 1);
        let equipment = hand | if kind >= 3 { 1 << (kind - 1) } else { 0 };
        data.extend((equipment | 2048).to_be_bytes());
        data.extend(equipment.to_be_bytes());
        let mut supplies = [0; 7];
        if kind >= 3 {
            supplies[(kind - 3) as usize] = 3;
        }
        data.extend(supplies);
        w.roots.kit = Kit::read(&data).unwrap();
        w.roots.active = true;
        let mut game = EidolithRuntime::new(Default::default()).unwrap();
        let sid = game.vesper_decode(&w.encode_save()).unwrap();
        let rev = game.vesper().wild_frame()[10] as u32;
        assert!(game.road_use(sid, rev, 85, 0));
        let mut landed = false;
        for _ in 0..350 {
            game.vesper_step_tick(0., false);
            let p = game.vesper().wild_frame();
            if p[14] != 1 || p[5] & 1 == 0 || (p[15] * 2 - p[6]).abs() > 1 {
                continue;
            }
            let dx = p[2] as f64 / 16. - game.vesper().x;
            let dy = p[3] as f64 / 16. - game.vesper().y;
            let pack = |dx: i32, dy: i32| dx << 16 | (dy & 65535);
            let x = (dx * 100. / dx.hypot(dy)).round() as i32;
            let y = (dy * 100. / dx.hypot(dy)).round() as i32;
            let rev = p[10] as u32;
            let prev = game.vesper().roots.kit.encode();
            assert_eq!(game.presentation_page(96)[24] >> 8 & 15, kind);
            assert!(!game.road_use(sid + 1, rev, 263, pack(x, y)));
            assert!(!game.road_use(sid, rev, 263, 0));
            assert!(!game.road_use(sid, rev, 263, pack(110, 0)));
            assert_eq!(prev, game.vesper().roots.kit.encode());
            assert!(game.road_use(sid, rev, 263, pack(x, y)));
            assert!(!game.road_use(sid, rev, 263, pack(x, y)));
            let start = game.presentation_page(96);
            assert_eq!(start[27] & 15, kind);
            assert!((start[24] & 255) < 120);
            assert_eq!(p[12], game.vesper().wild_frame()[12]);
            if kind >= 3 {
                assert_eq!(
                    game.vesper().roots.kit.encode()[13 + (kind - 3) as usize],
                    2
                );
            }
            let mut moved = false;
            for _ in 0..30 {
                game.vesper_step_tick(0., false);
                let now = game.presentation_page(96);
                moved |= now[25] != start[25] || now[26] != start[26];
                if (now[27] >> 12) & 15 != 0 {
                    break;
                }
            }
            let after = game.vesper().wild_frame();
            assert!(
                moved && after[12] < p[12],
                "kind {kind}, start {start:?}, after {after:?}"
            );
            assert_eq!(after[5] & 16 != 0, kind == 1 || kind == 4);
            assert_eq!((after[5] >> 11) & 4095, p[12] - after[12]);
            let saved = game.vesper_encode();
            let mut resumed = EidolithRuntime::new(Default::default()).unwrap();
            resumed.vesper_decode(&saved).unwrap();
            assert_eq!(&resumed.presentation_page(96)[24..], &[0; 4]);
            assert_eq!(resumed.vesper().roots.kit, game.vesper().roots.kit);
            landed = true;
            break;
        }
        assert!(landed);
    }
}

#[test]
fn spellflight_ward_at_the_bell() {
    use eidolith::{kit::Kit, runtime::EidolithRuntime};
    let mut w = home(40101, 82);
    for _ in 0..170 {
        let p = w.wild_frame();
        let x = w.x.floor() as i32;
        let y = (w.y + 0.72).round() as i32;
        if p[11] == 2 {
            idle(&mut w, 510);
            if w.wild_frame()[11] == 2 {
                break;
            }
            continue;
        }
        if p[26] == 84 {
            play(&mut w, 84)
        } else if p[8] == 80 {
            play(&mut w, 80)
        } else {
            mine(&mut w, x, y)
        }
        land(&mut w);
    }
    assert_eq!(w.wild_frame()[11], 2);

    mine(&mut w, -14, 95);
    mine(&mut w, -15, 95);
    play(&mut w, 85);
    middle(&mut w);
    play(&mut w, 89);
    let mut data = b"KIT1".to_vec();
    data.push(0);
    let staff = 1u32 << 27;
    data.extend((staff | 2048).to_be_bytes());
    data.extend(staff.to_be_bytes());
    data.extend([0; 7]);
    w.roots.kit = Kit::read(&data).unwrap();
    w.roots.active = true;
    let mut game = EidolithRuntime::new(Default::default()).unwrap();
    let sid = game.vesper_decode(&w.encode_save()).unwrap();
    let p = game.vesper().wild_frame();
    println!("Bell ready {:?}, stock {:?}", p, game.vesper().inventory);
    assert!(game.road_use(sid, p[10] as u32, 85, 0));
    for _ in 0..300 {
        game.vesper_step_tick(0., false);
        let p = game.vesper().wild_frame();
        if p[14] != 1 || p[5] & 1 == 0 {
            continue;
        }
        let dx = p[2] as f64 / 16. - game.vesper().x;
        let dy = p[3] as f64 / 16. - game.vesper().y;
        let x = (dx * 100. / dx.hypot(dy)).round() as i32;
        let y = (dy * 100. / dx.hypot(dy)).round() as i32;
        let pack = |x: i32, y: i32| x << 16 | (y & 65535);
        let rev = p[10] as u32;
        assert!(game.road_use(sid, rev, 261, 0));
        assert_eq!(game.presentation_page(96)[18], 600);
        let rev = game.vesper().wild_frame()[10] as u32;
        assert!(!game.road_use(sid, rev, 263, 0));
        assert_eq!(game.presentation_page(96)[18], 600);
        assert!(game.road_use(sid, rev, 263, pack(x, y)));
        assert_eq!(game.presentation_page(96)[24] & 255, 30);
        for _ in 0..20 {
            game.vesper_step_tick(0., false);
            if (game.presentation_page(96)[27] >> 12) & 15 != 0 {
                break;
            }
        }
        let after = game.vesper().wild_frame();
        assert!(game.presentation_page(96)[18] > 570);
        assert_ne!(after[5] & (1 << 23), 0);
        assert_eq!(after[5] & 16, 16);
        assert!(after[12] < p[12]);
        return;
    }
    panic!("No opening");
}

#[test]
fn starter_throw_parry_and_relic_from_played_world() {
    use eidolith::runtime::EidolithRuntime;
    for seed in [40101, 40202, 40303] {
        let mut game = EidolithRuntime::new(Default::default()).unwrap();
        let sid = game.vesper_decode(&home(seed, 81).encode_save()).unwrap();
        let mut actions = 0;
        let mut parries = 0;
        let mut threw = false;
        let mut claimed = false;
        let mut last_hp = 180;
        assert!(game.road_use(sid, game.vesper().wild_frame()[10] as u32, 85, 0));
        for _ in 0..1800 {
            game.vesper_step_tick(0., false);
            let w = game.vesper().wild_frame();
            let rev = w[10] as u32;
            assert_eq!(w[16], 3);
            match w[14] {
                1 if w[15] == 6 => {
                    let rig = game.vesper().leviathan.get().unwrap().boss_rig.as_ref().unwrap();
                    assert_eq!(rig.parts[0].broken, actions == 0);
                    if actions > 0 {
                        assert_eq!(rig.parts[0].hp, rig.parts[0].max_hp);
                    }
                    assert!(game.road_use(sid, rev, 262, 0));
                }
                1 if !threw && w[5] & 1 != 0 && w[15] * 2 <= w[6] => {
                    let x = f64::from(w[2]) / 16. - game.vesper().x;
                    let y = f64::from(w[3]) / 16. - game.vesper().y;
                    let aim = (((x * 100. / x.hypot(y)).round() as i32) << 16)
                        | ((y * 100. / x.hypot(y)).round() as i32 & 65535);
                    assert!(game.road_use(sid, rev, 263, aim));
                    assert!(!game.road_use(sid, rev, 263, aim));
                    assert_eq!(game.vesper().wild_frame()[12], w[12]);
                    threw = true;
                }
                3 if w[8] == 88 => {
                    assert_eq!((w[5] >> 24) & 7, 1);
                    parries += 1;
                    if actions == 0 {
                        assert!(w[12] < last_hp && w[5] & 16 != 0);
                    }
                    assert!(game.road_use(sid, rev, 258, 65536 - 100));
                    last_hp = game.vesper().wild_frame()[12];
                    if actions == 0 {
                        // The starter axe opened the actual plate. A perfect
                        // defense earns 90 damage, the exposed core takes 126.
                        assert_eq!(w[12] - last_hp, 126);
                        let rig = game.vesper().leviathan.get().unwrap().boss_rig.as_ref().unwrap();
                        assert_eq!(rig.hp, last_hp as f32);
                        assert!(rig.parts[0].broken && rig.parts[0].hp == 0.);
                        assert_eq!(rig.parts[1].hp, rig.hp);
                    }
                    actions += 1;
                }
                4 => {
                    assert!(game.road_use(sid, rev, 89, 0));
                    claimed = true;
                    break;
                }
                _ => {}
            }
        }
        assert!(claimed && threw && actions > 0 && parries == actions);
        let mut after = EidolithRuntime::new(Default::default()).unwrap();
        after.vesper_decode(&game.vesper_encode()).unwrap();
        assert_eq!(after.vesper().wild_frame()[12] & 1, 1);
        assert_eq!(after.presentation_page(96)[23], 1);
        assert_eq!(&after.presentation_page(96)[24..], &[0; 4]);
    }
}

#[test]
fn a_late_parry_turns_the_regents_attack_into_a_living_bloom() {
    use eidolith::runtime::EidolithRuntime;
    for seed in [40101, 40202, 40303, 513008] {
        let mut game = EidolithRuntime::new(Default::default()).unwrap();
        let sid = game.vesper_decode(&home(seed, 81).encode_save()).unwrap();
        assert!(game.road_use(sid, game.vesper().wild_frame()[10] as u32, 85, 0));
        let mut launched = false;
        let mut resolved = false;
        let mut wounded = false;
        for _ in 0..1800 {
            game.vesper_step_tick(0., false);
            let w = game.vesper().wild_frame();
            let rev = w[10] as u32;
            let page = game.presentation_page(96);
            let kind = (page[24] >> 8) & 15;
            if w[14] == 3 && w[16] == 2 && !wounded {
                // Take one real hit, then defend on the next warning.
                assert_ne!(kind, 7);
                assert!(!game.road_use(sid, rev, 263, 65436));
                wounded = true;
            }
            if wounded && w[14] == 1 && w[15] == 6 {
                assert!(game.road_use(sid, rev, 262, 0));
            }
            if !launched && w[14] == 3 && kind == 7 && page[24] & 4096 != 0 {
                let dx = f64::from(w[2]) / 16. - game.vesper().x;
                let dy = f64::from(w[3]) / 16. - game.vesper().y;
                let aim = (((dx * 100. / dx.hypot(dy)).round() as i32) << 16)
                    | ((dy * 100. / dx.hypot(dy)).round() as i32 & 65535);
                assert_eq!(w[16], 2);
                assert!(game.road_use(sid, rev, 263, aim));
                let after = game.presentation_page(96);
                assert_eq!(after[27] & 15, 7);
                assert_eq!(after[24] & 255, (page[24] & 255) - 60);
                assert_eq!(game.vesper().wild_frame()[12], w[12]);
                assert!(!game.road_use(sid, game.vesper().wild_frame()[10] as u32, 263, aim));
                launched = true;
            }
            if launched && w[16] == 3 {
                assert!(w[12] < 180 && w[5] & (1 << 23) != 0);
                assert_eq!(w[8], 0);
                assert_ne!(kind, 7);
                resolved = true;
                break;
            }
        }
        assert!(
            wounded && launched && resolved,
            "failed to reverse on {seed}"
        );
    }
}

#[test]
fn split_plate_still_requires_defense_and_rewards_a_real_bloom_hit() {
    use eidolith::runtime::EidolithRuntime;
    for (split, defend) in [(true, false), (false, true), (true, true)] {
        let mut game = EidolithRuntime::new(Default::default()).unwrap();
        let sid = game.vesper_decode(&home(40101, 81).encode_save()).unwrap();
        assert!(game.road_use(sid, game.vesper().wild_frame()[10] as u32, 85, 0));
        let mut threw = false;
        let mut casting_from = None;
        let mut resolved = false;
        for _ in 0..500 {
            game.vesper_step_tick(0., false);
            let w = game.vesper().wild_frame();
            let rev = w[10] as u32;
            let aim = {
                let x = f64::from(w[2]) / 16. - game.vesper().x;
                let y = f64::from(w[3]) / 16. - game.vesper().y;
                (((x * 100. / x.hypot(y)).round() as i32) << 16)
                    | ((y * 100. / x.hypot(y)).round() as i32 & 65535)
            };
            if w[14] == 1 && split && !threw && w[5] & 1 != 0 && w[15] * 2 <= w[6] {
                assert!(game.road_use(sid, rev, 263, aim));
                threw = true;
            } else if w[14] == 1 && w[15] == 6 {
                assert_eq!(w[5] & 24 == 24, split);
                if defend {
                    assert!(game.road_use(sid, rev, 262, 0));
                }
            } else if w[14] == 3 {
                if !defend {
                    assert_eq!(w[16], 2);
                    assert_eq!(w[5] & 25, 24);
                    assert!(!game.road_use(sid, rev, 258, aim));
                    assert!(!game.road_use(sid, rev, 263, aim));
                    resolved = true;
                    break;
                }
                if let Some(before) = casting_from {
                    if before != w[12] {
                        // The same aimed Briar bloom has the exposed bonus
                        // only after the starter axe split this cycle's plate.
                        assert_eq!(before - w[12], if split { 112 } else { 80 });
                        assert_eq!(w[5] & 1, 0);
                        let rig = game.vesper().leviathan.get().unwrap().boss_rig.as_ref().unwrap();
                        assert_eq!(rig.hp, w[12] as f32);
                        resolved = true;
                        break;
                    }
                } else {
                    assert_eq!(game.presentation_page(96)[24] >> 8 & 31, 16 + 7);
                    assert!(game.road_use(sid, rev, 263, aim));
                    casting_from = Some(w[12]);
                }
            }
        }
        assert!(resolved && threw == split);
    }
}
