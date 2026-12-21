//! Living Planet IV — Combined M3 (minerals, tools, VPC1+VSPR v5, shelter, anti-duplication)
//! × #177 (Ruin Trails TRL1 verbs 60–79 & Classic Three Waterworks) cross-feature regression tests.

use eidolith::{
    genesis::Size,
    vesper_world::{VesperWorld, TILE_LUMEN},
    worldforge::WorldKey,
};

fn cont(seed: i64, size: Size, id_byte: u8) -> VesperWorld {
    VesperWorld::begin_continental(
        WorldKey {
            seed,
            size,
            id: [id_byte; 16],
        },
        7,
    )
    .expect("begin continental")
}

fn reopen(w: &VesperWorld, sid: u64) -> VesperWorld {
    let bytes = w.encode_save();
    let decoded = VesperWorld::decode_save(&bytes, sid).expect("VPC1(VSPR v5) reopen must succeed");
    assert_eq!(decoded.encode_save(), bytes, "round-trip bytes must match");
    assert_eq!(decoded.ruins(), w.ruins(), "ruin sites must stay immutable across reopen");
    decoded
}

fn walk(w: &mut VesperWorld, x: i32) {
    for tick in 0..9000 {
        let dx = x as f64 + 0.5 - w.x;
        if dx.abs() < 0.08 && w.is_grounded() {
            return;
        }
        let next = (w.x + dx.signum() * 0.44).floor() as i32;
        let jump =
            w.is_grounded() && w.surface(next) < (w.y + 0.72).round() as i32 && tick % 2 == 0;
        w.step_tick((dx / 0.11).clamp(-1., 1.), jump);
    }
    panic!("seed {} stuck at {} toward {}", w.seed, w.x, x)
}

fn press(w: &mut VesperWorld, verb: i32) {
    let f = w.field_frame();
    assert_eq!(f[0], verb, "expected verb {verb}, got {f:?}");
    let r = f[1] as u32;
    let sid = w.world_session_id;
    assert!(!w.trail_use(sid + 1, r, verb), "stale session must be refused");
    assert!(!w.trail_use(sid, r ^ 1, verb), "stale revision must be refused");
    assert!(w.trail_use(sid, r, verb), "legal verb {verb} must succeed");
    assert!(!w.trail_use(sid, r, verb), "duplicate verb {verb} must be refused");
}

fn wait(w: &mut VesperWorld, verb: i32) {
    for _ in 0..300 {
        if w.field_frame()[0] == verb {
            return;
        }
        w.step_tick(0., false);
    }
    panic!("timed out waiting for verb {verb}: {:?}", w.field_frame());
}

#[test]
fn continental_tiny_8_belfry_preserves_m3_minerals_and_tool_tier() {
    let mut w = cont(8, Size::Tiny, 0x08);
    w.flint = 4;
    w.copper = 3;
    w.iron = 2;
    w.tool_tier = 2;
    // Start with zero stone so the player genuinely salvages masonry (verb 61) first.
    let site = w.ruins().unwrap().0[0].expect("seed 8 ridge belfry");
    walk(&mut w, site.x);
    press(&mut w, 61);
    wait(&mut w, 63);
    press(&mut w, 63);

    w = reopen(&w, 9);
    assert_eq!((w.tool_tier, w.flint, w.copper, w.iron), (2, 4, 3, 2));
    press(&mut w, 64);
    for _ in 0..18 {
        w.step_tick(0., false);
    }
    assert!(w.y < (site.y - 5) as f64, "reopened braced vane must still lift");
}

#[test]
fn continental_tiny_0_gallery_pick_never_downgrades_copper_pick() {
    let mut w = cont(0, Size::Tiny, 0x10);
    // Player already forged Copper Pick (tool_tier=2) before reaching the Gallery.
    w.tool_tier = 2;
    w.copper = 1;
    w.iron = 3;

    let site = w.ruins().unwrap().0[1].expect("seed 0 gallery");
    walk(&mut w, site.x);
    for _ in 0..site.detail {
        wait(&mut w, 65);
        press(&mut w, 65);
    }
    wait(&mut w, 66);
    press(&mut w, 66);

    w = reopen(&w, 12);
    assert!(w.owns_mossbound_pick, "gallery pick claim must persist");
    assert_eq!(w.tool_tier, 2, "gallery pick must NEVER downgrade Copper Pick tool_tier");
    assert_eq!((w.copper, w.iron), (1, 3));

    press(&mut w, 68);
    for _ in 0..90 {
        w.step_tick(0., false);
        if w.y < (site.y - 1) as f64 {
            break;
        }
    }
    assert!(w.y < (site.y - 1) as f64, "echo lift must still work after reopen");
}

#[test]
fn continental_tiny_1_shoal_beacon_preserves_full_mineral_pack_and_lamp() {
    let mut w = cont(1, Size::Tiny, 0x21);
    w.flint = 12;
    w.copper = 7;
    w.iron = 5;
    w.tool_tier = 1;

    let site = w.ruins().unwrap().0[2].expect("seed 1 shoal");
    walk(&mut w, site.x);
    press(&mut w, 70);
    wait(&mut w, 72);
    press(&mut w, 72);

    w = reopen(&w, 15);
    assert_eq!(w.lamp_count, 1);
    assert_eq!(w.inventory[usize::from(TILE_LUMEN)], 2);
    assert_eq!((w.tool_tier, w.flint, w.copper, w.iron), (1, 12, 7, 5));
    assert_eq!(w.field_frame()[0], 74, "renewable beacon trade must remain ready");
}

#[test]
fn classic_waterworks_and_continental_profiles_never_cross_over() {
    for seed in [0i64, 1, 9, 8] {
        let classic = VesperWorld::begin(seed, 1);
        assert!(classic.continental_key().is_none());
        assert!(classic.ruins().is_none(), "Classic seed {seed} must not expose Continental trails");
        let cont_w = cont(seed, Size::Tiny, 0x77);
        assert!(cont_w.continental_key().is_some());
        assert!(cont_w.ruins().is_some(), "Continental seed {seed} must use Ruin Trails planner");
    }
}
