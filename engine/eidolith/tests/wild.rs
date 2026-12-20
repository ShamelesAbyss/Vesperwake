use eidolith::{genesis::Size, vesper_world::*, worldforge::WorldKey};
fn world(seed: i64) -> VesperWorld {
    VesperWorld::begin_continental(
        WorldKey {
            seed,
            size: Size::Tiny,
            id: [6; 16],
        },
        91,
    )
    .unwrap()
}
fn walk(w: &mut VesperWorld, column: i32) {
    for _ in 0..10000 {
        let d = column as f64 + 0.5 - w.x;
        if d.abs() < 0.07 && w.is_grounded() {
            return;
        }
        let jump = w.is_grounded()
            && w.surface((w.x + d.signum() * 0.44).floor() as i32) < (w.y + 0.72).round() as i32;
        w.step_tick((d / 0.11).clamp(-1., 1.), jump)
    }
    panic!("stuck {} {}", w.x, w.y)
}
#[test]
fn salvage_changes_the_flight() {
    let mut w = world(8);
    walk(&mut w, 22);
    let mut quiet = w.clone();
    let f = w.field_frame();
    assert_eq!(f[0], 61);
    assert!(w.trail_use(91, f[1] as u32, 61));
    for _ in 0..27 {
        for _ in 0..4 {
            let _ = quiet.wild_frame();
        }
        quiet.step_tick(0., false);
        w.step_tick(0., false);
    }
    println!(
        "control {:?} disturbed {:?}",
        quiet.wild.animals[0], w.wild.animals[0]
    );
    assert_eq!(w.wild.animals[0].intent, 3);
    assert_ne!(w.wild.animals[0].goal, quiet.wild.animals[0].goal);
    for _ in 0..150 {
        w.step_tick(0., false);
    }
    assert_ne!(w.wild.animals[0].intent, 3);
    walk(&mut w, 90);
    assert!(!w.wild.animals[0].awake);
    walk(&mut w, 22);
    assert!(w.wild.animals[0].awake);
}
#[test]
fn shoal_respects_water() {
    let mut w = world(1);
    walk(&mut w, 369);
    for _ in 0..512 {
        w.step_tick(0., false);
        let a = w.wild.animals[2];
        assert!(a.awake);
        let (x, y) = (a.x.div_euclid(16), a.y.div_euclid(16));
        assert_eq!(w.tile(x, y), 0);
        assert_eq!(
            w.continental_cell(x, y).unwrap().matter,
            eidolith::genesis::Matter::Water
        );
    }
}
