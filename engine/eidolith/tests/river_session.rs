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
    let p = rt.vesper().roots_frame(4);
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
    walk(&mut rt, -7);
    for y in 8..=13 {
        mine(&mut rt, sid, -7, y);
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
    let before = rt.vesper().roots.leat.as_ref().unwrap();
    assert_eq!(before.water.boundary_handoff_pending, 25);
    assert_eq!(before.water.wheel_rpm, 15);
    let b = rt.vesper_encode();
    assert_eq!(b[5], 4);
    let mut resumed = Game::new(Default::default()).unwrap();
    let new = resumed.vesper_decode(&b).unwrap();
    assert_eq!(resumed.vesper().roots.leat.as_ref().unwrap(), before);
    assert_eq!(resumed.vesper_encode(), b);
    tick(&mut resumed, 301);
    tick(&mut rt, 301);
    assert_eq!(resumed.vesper_encode(), rt.vesper_encode());
    act(&mut resumed, new, 198);
    tick(&mut resumed, 60);
    assert_eq!(resumed.vesper().roots_frame(4)[14], 0);
    act(&mut resumed, new, 199);
    tick(&mut resumed, 60);
    assert_eq!(resumed.vesper().roots_frame(4)[14], 15);
    act(&mut resumed, new, 196);
    tick(&mut resumed, 36);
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
    assert!(resumed.vesper().roots.leat.is_none());
    assert!(!resumed.road_use(new, resumed.vesper().roots_frame(4)[1] as u32, 190, 0));
}
