#![cfg(feature = "horizon-comparison")]
use eidolith::{genesis::Size, vesper_world::VesperWorld, worldforge::WorldKey};
fn compare(world: &VesperWorld, x: i32, y: i32) {
    let mut out = [255; 47 * 27 + 1];
    assert_eq!(world.sample_viewport(x, y, 47, 27, &mut out), 47 * 27);
    assert_eq!(out[47 * 27], 255);
    for (i, &value) in out[..47 * 27].iter().enumerate() {
        let (u, v) = (x + (i % 47) as i32, y + (i / 47) as i32);
        assert_eq!(
            value,
            world.tile(u, v),
            "key={:?} v{} at ({u},{v}) epoch={}",
            world.continental_key(),
            world.terrain_version(),
            world.terrain_epoch
        );
    }
}
#[test]
fn reversals_eviction_edits_reopen() {
    for seed in include_str!("../../../tests/watershed-cohort.txt")
        .lines()
        .map(|s| s.parse().unwrap())
    {
        let key = WorldKey {
            seed,
            id: [1; 16],
            size: Size::Tiny,
        };
        let mut w = VesperWorld::begin_continental_versioned(key, 3, 1).unwrap();
        let x = w.x.floor() as i32;
        let y = w.surface(x);
        let start = w.encode_save();
        let path: Vec<_> = (-520..508)
            .step_by(43)
            .map(|u| (u, w.surface(u) - 12))
            .chain((-100..280).step_by(21).map(|v| (-8, v)))
            .collect();
        for &(u, v) in path.iter().chain(path.iter().rev()) {
            compare(&w, u, v);
        }
        compare(&w, x - 7, y - 3);
        assert_eq!(start, w.encode_save());
        let [_, pages, _, reused, evicted, _] = w.horizon_view_stats().unwrap();
        assert!(pages <= 256 && reused > 0 && evicted > 0);
        assert!(w.clone().horizon_view_stats().is_none());
        for _ in 0..12 {
            w.step_tick(0., false);
        }
        let before = w.horizon_view_stats().unwrap();
        assert!(w.mine(1, 1, x, y));
        compare(&w, x - 7, y - 3);
        let after = w.horizon_view_stats().unwrap();
        assert_eq!(before[2], after[2]);
        assert_eq!(after[3] - before[3], 47 * 27);
        assert_eq!(after[5], before[5]);
        w.world_session_id += 1;
        compare(&w, x - 7, y - 3);
        assert_eq!(w.horizon_view_stats().unwrap()[5], before[5] + 1);
        compare(&w, -510, 0);
        let cold = VesperWorld::decode_save(&w.encode_save(), 2).unwrap();
        assert!(cold.horizon_view_stats().is_none());
        compare(&cold, x - 7, y - 3);
        assert_eq!(cold.tile(x, y), 0);
        let old = VesperWorld::begin_deep_country(key, 1).unwrap();
        compare(&old, -9, -7);
        assert!(old.horizon_view_stats().is_none());
    }
}
