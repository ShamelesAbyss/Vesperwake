//! Regression for LP5. Drive the actual runtime, with no direct mutations or channel fixture.
use eidolith::{
    genesis::Size,
    river_memory::select_waterworks,
    runtime::EidolithRuntime as Game,
    worldforge::{world_plan::ReservationKind, WorldKey},
};
fn start(seed: i64, id: u8) -> (Game, u64) {
    let mut rt = Game::new(Default::default()).unwrap();
    let sid = rt
        .vesper_begin_continental(WorldKey {
            seed,
            id: [id; 16],
            size: Size::Tiny,
        })
        .unwrap();
    for _ in 0..60 {
        rt.vesper_step_tick(0., false);
    }
    assert_eq!(rt.vesper().terrain_version(), 2);
    (rt, sid)
}
fn walk(rt: &mut Game, x: i32) {
    for _ in 0..720 {
        let dx = x as f64 + 0.5 - rt.vesper().x;
        if dx.abs() < 0.05 {
            return;
        }
        rt.vesper_step_tick((dx / 0.11).clamp(-1., 1.), false);
    }
    panic!("walk to {x} stalled at {},{}", rt.vesper().x, rt.vesper().y)
}
fn act(rt: &mut Game, sid: u64, v: i32) {
    let p = rt.vesper().roots_frame(match v {
        144 => 2,
        210..=214 => 5,
        _ => 4,
    });
    assert!(
        rt.road_use(sid, p[1] as u32, v, 0),
        "river action {v} absent or refused: {p:?}"
    );
    assert!(!rt.road_use(sid, p[1] as u32, v, 0), "replayed request");
}
#[test]
fn the_same_world_resumes_flow() {
    let (mut rt, sid) = start(40101, 19);
    let w = rt.vesper();
    let plan = w.world_plan().unwrap();
    let site = select_waterworks(plan);
    let x = site.anchor_x;
    let ore = plan
        .reservation(ReservationKind::EarlyDiscovery)
        .unwrap()
        .anchor_x;
    println!("{site:?} spawn {} {} early {ore}", w.x, w.y);
    for y in 5..=11 {
        println!(
            "{}: {:?} {:?}",
            y,
            w.mineral_at(ore, y),
            (-3..=3).map(|i| w.tile(x + i, y)).collect::<Vec<_>>()
        );
    }
    walk(&mut rt, x - 1);
    act(&mut rt, sid, 190);
    for _ in 0..72 {
        rt.vesper_step_tick(0., false);
    }
    let frame = rt.vesper().roots_frame(4);
    assert!(frame[14] > 0);
    let b = rt.vesper_encode();
    let mut restart = Game::new(Default::default()).unwrap();
    restart.vesper_decode(&b).unwrap();
    assert_eq!(restart.vesper_encode(), b);
    assert_eq!(restart.vesper().roots_frame(4), frame);
    for _ in 0..251 {
        rt.vesper_step_tick(0., false);
        restart.vesper_step_tick(0., false);
    }
    assert_eq!(restart.vesper_encode(), rt.vesper_encode());
}
fn tick(rt: &mut Game, n: usize) {
    for _ in 0..n {
        rt.vesper_step_tick(0., false);
    }
}
// Inspect actual stereo samples and callback diagnostics independently of
// game-side requests. A save reload must not reconstruct extra loop voices.
fn listen(rt: &mut Game, audio: &mut eidolith::runtime::EidolithAudioStream, mode: u8, rpm: u8) {
    let mut pcm = [0f32; 1024];
    for _ in 0..3 {
        audio.render_interleaved_stereo(&mut pcm);
        assert!(pcm.iter().all(|x| x.is_finite() && x.abs() <= 1.0));
        assert!(pcm.iter().any(|x| x.abs() > 0.0001));
        let report = rt.export_sentinel_json();
        assert!(
            report.contains(&format!(
                "\"water_mode\":{mode},\"water_rpm\":{rpm},\"water_voices\":1,"
            )),
            "{report}"
        );
    }
}
fn mine(rt: &mut Game, sid: u64, x: i32, y: i32) {
    use eidolith::vesper_world::{MINE_MINED, MINE_WORKING};
    for _ in 0..180 {
        tick(rt, 1);
        match rt.vesper_work_mine(sid, rt.vesper().clock_ticks as u64, x, y) {
            MINE_MINED => {
                tick(rt, 28);
                return;
            }
            MINE_WORKING => (),
            v => panic!("mine {x} {y} returned {v}"),
        }
    }
    panic!("no break");
}
fn wild(rt: &mut Game, sid: u64, v: i32) {
    let p = rt.vesper().wild_frame();
    assert!(
        rt.road_use(sid, p[10] as u32, v, 0),
        "wild {v} refused {p:?}"
    );
}
#[test]
fn from_flint_to_a_metered_current() {
    let (mut rt, sid) = start(40101, 31);
    let mut audio = rt.take_audio_stream().unwrap();
    listen(&mut rt, &mut audio, 1, 0);
    assert!(rt.vesper().roots.leat.is_none());
    walk(&mut rt, -7);
    assert_eq!((rt.vesper().roots_frame(4)[10] >> 21) & 3, 1);
    for y in 8..=13 {
        mine(&mut rt, sid, -7, y);
        assert_eq!(
            (rt.vesper().roots_frame(4)[10] >> 21) & 3,
            if y == 8 { 2 } else { 0 }
        );
    }
    for x in [-8, -6] {
        mine(&mut rt, sid, x, 13);
    }
    mine(&mut rt, sid, -8, 14);
    assert!(rt.vesper_craft(2, 1));
    wild(&mut rt, sid, 81);
    tick(&mut rt, 18);
    wild(&mut rt, sid, 83);
    walk(&mut rt, -12);
    tick(&mut rt, 45);
    act(&mut rt, sid, 193);
    act(&mut rt, sid, 190);
    tick(&mut rt, 240);
    assert_eq!(rt.vesper().roots_frame(4)[18], 0);
    wild(&mut rt, sid, 85);
    for _ in 0..5000 {
        tick(&mut rt, 1);
        let p = rt.vesper().wild_frame();
        match p[14] {
            1 => {
                tick(&mut rt, 24);
                wild(&mut rt, sid, if p[19] % 2 == 1 { 86 } else { 87 })
            }
            3 if p[8] == 88 => wild(&mut rt, sid, 88),
            4 => {
                wild(&mut rt, sid, 89);
                break;
            }
            _ => (),
        }
    }
    assert_eq!(rt.vesper().wild_frame()[23], 1);
    act(&mut rt, sid, 192);
    assert!(rt.vesper().aqueduct_sluice_open());
    tick(&mut rt, 191);
    act(&mut rt, sid, 193);
    println!(
        "earned {:?} {:?}",
        rt.vesper().inventory,
        rt.vesper().roots_frame(4)
    );
    act(&mut rt, sid, 194);
    act(&mut rt, sid, 195);
    act(&mut rt, sid, 197);
    tick(&mut rt, 59);
    listen(&mut rt, &mut audio, 2, 15);
    let before = rt.vesper().roots.leat.as_ref().unwrap();
    assert_eq!(before.water.boundary_handoff_pending, 25);
    assert_eq!(before.water.wheel_rpm, 15);
    let b = rt.vesper_encode();
    assert_eq!(b[5], 4);
    let mut resumed = Game::new(Default::default()).unwrap();
    let new = resumed.vesper_decode(&b).unwrap();
    assert_eq!(resumed.vesper().roots.leat.as_ref().unwrap(), before);
    let mut audio = resumed.take_audio_stream().unwrap();
    listen(&mut resumed, &mut audio, 2, 15);
    assert_eq!(resumed.vesper_encode(), b);
    tick(&mut resumed, 301);
    tick(&mut rt, 301);
    assert_eq!(resumed.vesper_encode(), rt.vesper_encode());
    act(&mut resumed, new, 198);
    tick(&mut resumed, 60);
    listen(&mut resumed, &mut audio, 1, 0);
    assert_eq!(resumed.vesper().roots_frame(4)[14], 0);
    act(&mut resumed, new, 199);
    tick(&mut resumed, 60);
    listen(&mut resumed, &mut audio, 2, 15);
    assert_eq!(resumed.vesper().roots_frame(4)[14], 15);
    act(&mut resumed, new, 196);
    tick(&mut resumed, 36);
    listen(&mut resumed, &mut audio, 2, 60);
    assert_eq!(resumed.vesper().roots_frame(4)[14], 60);
    assert!(resumed
        .vesper()
        .roots
        .leat
        .as_ref()
        .unwrap()
        .water
        .conservation_holds());
    let lifted = resumed.vesper().roots_frame(4);
    assert_eq!(lifted[10] >> 24, -7);
    assert_ne!(lifted[10] & 8192, 0);
    walk(&mut resumed, -10);
    act(&mut resumed, new, 209);
    assert_eq!(resumed.vesper().inventory[2], 0);
    walk(&mut resumed, 0);
    for _ in 0..2 {
        act(&mut resumed, new, 144);
        tick(&mut resumed, 30);
    }
    let shaft = resumed.vesper().roots_frame(4);
    assert_eq!(shaft[10] >> 24, 0);
    assert_eq!(resumed.vesper().tile(-1, 9), 2);
    let before = resumed.vesper().roots_frame(4);
    act(&mut resumed, new, 206);
    let after = resumed.vesper().roots_frame(4);
    assert_eq!(after[27], 0);
    assert_eq!(after[13], before[13] + before[27]);
    assert_eq!(resumed.vesper().tile(-1, 9), 0);
    for _ in 0..36 {
        tick(&mut resumed, 1);
        let current = &resumed.vesper().roots.leat.as_ref().unwrap().water;
        if current.wheel_rpm == 0 {
            assert!(current.active_flow_rate <= 25)
        }
        assert!(current.conservation_holds());
    }
    let p = resumed.vesper().roots_frame(4);
    assert_ne!(p[10] & 65536, 0);
    assert_eq!((p[27], p[14]), (25, 0));
    listen(&mut resumed, &mut audio, 3, 0);
    assert!(!p[3..7].contains(&193));
    act(&mut resumed, new, 208);
    // Change the belt while a metered packet is between the mill and Home.
    act(&mut resumed, new, 211);
    let b = resumed.vesper_encode();
    assert_eq!(b[5], 5);
    let belt = b.windows(4).position(|v| v == b"BLT1").unwrap();
    assert_eq!(b.windows(4).filter(|v| *v == b"LET1").count(), 1);
    for offset in [0, 7, 8, 24, 28, 33] {
        let mut altered = b.clone();
        altered[belt + offset] ^= 0x80;
        let n = altered.len() - 4;
        let crc = eidolith::vesper_world::crc32_ieee(&altered[..n]);
        altered[n..].copy_from_slice(&crc.to_be_bytes());
        assert!(resumed.vesper_decode(&altered).is_err());
        assert_eq!(resumed.vesper_encode(), b);
    }
    let mut resumed = Game::new(Default::default()).unwrap();
    let new = resumed.vesper_decode(&b).unwrap();
    assert_eq!(resumed.vesper_encode(), b);
    let mut audio = resumed.take_audio_stream().unwrap();
    listen(&mut resumed, &mut audio, 3, 0);
    let p = resumed.vesper().roots_frame(4);
    assert_eq!((p[24], p[25]), (0, 9));
    tick(&mut resumed, 240);
    act(&mut resumed, new, 193);
    mine(&mut resumed, new, -3, 8);
    tick(&mut resumed, 24);
    listen(&mut resumed, &mut audio, 1, 0);
    let p = resumed.vesper().roots_frame(4);
    assert_eq!(p[10] & 65536, 0);
    assert_eq!(p[10] >> 24, -3);
    assert!(!p[3..7].contains(&193));
    act(&mut resumed, new, 209);
    tick(&mut resumed, 24);
    assert_ne!(resumed.vesper().roots_frame(4)[10] & 65536, 0);
    listen(&mut resumed, &mut audio, 3, 0);
    act(&mut resumed, new, 207);
    tick(&mut resumed, 24);
    listen(&mut resumed, &mut audio, 2, 60);
    assert_eq!(resumed.vesper().roots_frame(4)[14], 60);
    assert!(resumed
        .vesper()
        .roots
        .leat
        .as_ref()
        .unwrap()
        .water
        .conservation_holds());
    let next = resumed
        .vesper_begin_continental(WorldKey {
            id: [37; 16],
            seed: 40101,
            size: Size::Tiny,
        })
        .unwrap();
    assert_ne!(next, new);
    listen(&mut resumed, &mut audio, 1, 0);
    assert!(resumed.vesper().roots.leat.is_none());
    resumed.vesper_begin(8);
    let mut pcm = [1f32; 512];
    audio.render_interleaved_stereo(&mut pcm);
    assert_eq!(pcm, [0.0; 512]);
    assert!(resumed
        .export_sentinel_json()
        .contains("\"water_voices\":0,"));
    assert!(!resumed.road_use(new, resumed.vesper().roots_frame(4)[1] as u32, 190, 0));
}
#[test]
fn banks_and_liners_follow_terrain_after_reload() {
    use eidolith::vesper_world::{PLACE_READY, TILE_AIR, TILE_EARTH, TILE_MOSS, TILE_STONE};
    for (seed, action, target) in [
        (1, 201, TILE_AIR),
        (0, 202, TILE_EARTH),
        (25, 203, TILE_STONE),
    ] {
        let (mut rt, sid) = start(seed, 41);
        let p = rt.vesper().roots_frame(4);
        let (x, y) = (p[15], p[16]);
        let (sx, sy) = if action == 201 {
            (x + 3 * x.signum(), y)
        } else {
            (x - 2 * x.signum(), y - 1)
        };
        assert_eq!(p[9], action - 199);
        if action == 202 {
            mine(&mut rt, sid, -1, y + 1)
        }
        if action == 203 {
            walk(&mut rt, p[21] - 1);
            mine(&mut rt, sid, p[21], y + 1);
        }
        walk(&mut rt, x);
        let before = rt.vesper().inventory;
        assert_eq!(
            rt.vesper().tile(sx, sy),
            if action == 201 { TILE_MOSS } else { TILE_AIR }
        );
        act(&mut rt, sid, 193);
        tick(&mut rt, 60);
        assert_eq!(rt.vesper().roots_frame(4)[14], 0);
        act(&mut rt, sid, action);
        assert_eq!(rt.vesper().tile(sx, sy), target);
        if action != 201 {
            assert_eq!(
                rt.vesper().inventory[target as usize],
                before[target as usize] - 1
            );
        } else {
            assert_eq!(rt.vesper().inventory[1], before[1] + 1);
        }
        tick(&mut rt, 48);
        let live = rt.vesper().roots_frame(4);
        assert!(
            live[14] > 0,
            "seed {seed} {live:?} lip {} {:?}",
            rt.vesper().tile(sx, sy),
            rt.vesper().roots.leat
        );
        if action == 201 {
            assert_eq!(
                rt.vesper_place(sid, rt.vesper().clock_ticks as u64, sx, sy, TILE_MOSS),
                PLACE_READY
            );
        } else {
            mine(&mut rt, sid, sx, sy)
        }
        tick(&mut rt, 48);
        let p = rt.vesper().roots_frame(4);
        assert_ne!(p[10] & 1024, 0);
        assert_eq!(p[14], 0);
        let b = rt.vesper_encode();
        let mut resumed = Game::new(Default::default()).unwrap();
        let new = resumed.vesper_decode(&b).unwrap();
        assert_eq!(resumed.vesper_encode(), b);
        act(&mut resumed, new, action);
        tick(&mut resumed, 48);
        assert!(resumed.vesper().roots_frame(4)[14] > 0);
        assert!(resumed
            .vesper()
            .roots
            .leat
            .as_ref()
            .unwrap()
            .water
            .conservation_holds());
    }
}
