//! Ordinary Deep Country gestures replayed via the authoritative Roots pages.
//! No inventory, location, victory or fixture data is inserted into the world.
use eidolith::{
    genesis::Size,
    vesper_world::{VesperWorld, TILE_AIR, TILE_EARTH},
    worldforge::{world_plan::ReservationKind, WorldKey},
};
fn world(seed: i64) -> VesperWorld {
    let mut w = VesperWorld::begin_deep_country(
        WorldKey {
            id: [54; 16],
            size: Size::Tiny,
            seed,
        },
        1,
    )
    .unwrap();
    assert_eq!(w.terrain_version(), 2);
    wait(&mut w, 16);
    assert_eq!(w.roots.timber, 0);
    assert_eq!(w.inventory, [0; 6]);
    w
}
fn wait(w: &mut VesperWorld, n: usize) {
    for _ in 0..n {
        w.step_tick(0., false);
    }
}
fn reopen(w: &VesperWorld) -> VesperWorld {
    let data = w.encode_save();
    let r = VesperWorld::decode_save(&data, w.world_session_id + 1).unwrap();
    assert_eq!(r.terrain_version(), 2);
    assert_eq!(r.continental_key(), w.continental_key());
    assert_eq!(r.encode_save(), data);
    r
}
fn walk(w: &mut VesperWorld, x: i32) {
    let target = f64::from(x) + 0.5;
    for _ in 0..300 {
        if (target - w.x).abs() < 0.06 && w.is_grounded() {
            return;
        }
        w.step_tick((target - w.x).signum(), false);
    }
    panic!("seed {} unreachable x={x} from x={} y={}", w.seed, w.x, w.y);
}
fn act(w: &mut VesperWorld, v: i32) {
    let p = w.roots_frame(match v {
        120..=143 => 1,
        144..=159 => 2,
        _ => 3,
    });
    assert!(
        p[3..7].contains(&v) && w.roots_use(w.world_session_id, p[1] as u32, v),
        "seed={} x={} y={} rejected {v} in {p:?}",
        w.seed,
        w.x,
        w.y
    );
}
fn layer(w: &VesperWorld, x: i32, y: i32) -> i32 {
    let offset = x - w.x.floor() as i32;
    let j = (y - w.y.floor() as i32 + 12) as usize;
    let packet = w.roots_frame(72 + offset.div_euclid(4));
    (packet[7 * offset.rem_euclid(4) as usize + j / 4] >> ((j % 4) * 8)) & 255
}
fn approach(seed: i64) -> VesperWorld {
    prepare_passage(world(seed), seed)
}
fn prepare_passage(mut w: VesperWorld, seed: i64) -> VesperWorld {
    let p = w.roots_frame(2);
    let (a, b) = (p[15], p[16]);
    assert_ne!(b, 0, "seed {seed} no starter plug found");
    let plan = w.world_plan().unwrap();
    let mouth = plan.reservation(ReservationKind::DescentMouth).unwrap();
    for col in a - 1..=a + 1 {
        for y in w.surface(col)..=b + 2 {
            assert!(plan.reservation_at(col, y + plan.y_offset).is_none());
        }
    }
    let tree = w.roots_frame(1)[26];
    eprintln!(
        "seed={seed} tree={tree} shaft={} floor={} plug={a},{b} descent={}",
        p[21], p[22], mouth.anchor_x
    );
    for v in 120..=123 {
        act(&mut w, v);
    }
    walk(&mut w, tree);
    for _ in 0..16 {
        if !w.roots_frame(1)[3..7].contains(&124) {
            break;
        }
        act(&mut w, 124);
        wait(&mut w, 14);
    }
    wait(&mut w, 24);
    act(&mut w, 125);
    assert!(w.roots.timber > 1);
    walk(&mut w, p[21]);
    assert_eq!(layer(&w, a, b - 1), 9);
    assert_eq!(layer(&w, a, b), 6);
    let mut faces = std::collections::BTreeSet::new();
    for _ in w.surface(p[21])..p[22] {
        faces.insert(w.roots_frame(2)[23]);
        act(&mut w, 144);
        wait(&mut w, 22);
    }
    assert!(faces.len() >= 4);
    assert_eq!(w.roots_frame(2)[17], 2);
    assert_eq!(layer(&w, a - 1, b + 1), 16);
    act(&mut w, 150);
    w = reopen(&w);
    assert_eq!(layer(&w, a - 1, b + 1), 18);
    assert_eq!(w.tile(a - 1, b + 1), TILE_AIR);
    act(&mut w, 151);
    assert_eq!(layer(&w, a - 1, b + 1), 16);
    act(&mut w, 145);
    assert_eq!(w.roots_frame(2)[19], 0);
    w
}
fn passage(seed: i64) {
    let mut w = approach(seed);
    let p = w.roots_frame(2);
    let (a, b) = (p[15], p[16]);
    let timber = w.roots.timber;
    act(&mut w, 147);
    assert_eq!(w.roots.timber, timber - 1);
    act(&mut w, 146);
    walk(&mut w, a);
    wait(&mut w, 360);
    w = reopen(&w);
    assert_eq!(w.roots.hearth.hp, 100);
    assert_eq!(w.roots_frame(2)[25], 0);
    assert_eq!(layer(&w, a, b - 1), 14);
    act(&mut w, 148);
    assert_eq!(w.roots.timber, timber);
    assert_eq!(w.roots_frame(2)[17], 3);
    walk(&mut w, a - 1);
    wait(&mut w, 360);
    assert_eq!(w.roots.hearth.hp, 100);
    assert!(w.roots_frame(2)[25] > 0);
    assert_eq!(w.tile(a, b + 1), TILE_EARTH);
    assert_eq!(w.roots_frame(2)[19], 0);
}
fn recovery(seed: i64) {
    let mut w = approach(seed);
    let p = w.roots_frame(2);
    let (a, b) = (p[15], p[16]);
    act(&mut w, 146);
    assert_eq!(w.roots_frame(2)[17], 3);
    let (timber, stock) = (w.roots.timber, w.inventory);
    walk(&mut w, a);
    wait(&mut w, 110);
    assert_eq!(w.roots_frame(2)[14], 1);
    assert!(w.roots_frame(2)[3..7].contains(&149));
    wait(&mut w, 280);
    assert_eq!(w.roots.hearth.hp, 0);
    assert!(!w.blocked(w.x, w.y));
    w = reopen(&w);
    act(&mut w, 160);
    wait(&mut w, 70);
    w = reopen(&w);
    assert_eq!(w.roots_frame(2)[19], 0);
    assert_eq!(w.tile(a, b + 1), TILE_EARTH);
    assert_eq!(layer(&w, a, b + 1), 9);
    let q = w.roots_frame(3);
    assert_eq!(q[23], timber);
    assert!(!q[3..7].contains(&161));
    let lip = if a > 0 { a - 2 } else { a + 2 };
    walk(&mut w, lip);
    eprintln!("seed {seed}: marker ({},{}), retrieved from x={lip}, restored timber={timber}, tiles={stock:?}",q[21],q[22]);
    act(&mut w, 161);
    assert_eq!(w.roots.timber, timber);
    assert_eq!(w.inventory, stock);
    assert!(!reopen(&w).roots_frame(3)[3..7].contains(&161));
}
#[test]
fn deep_shallow_lens_safe_and_fatal() {
    for seed in [40101, 40202, 40303, 8] {
        passage(seed);
        recovery(seed);
    }
}

#[test]
fn permanent_hero_real_cave_in_and_surveyor_succession() {
    let key = WorldKey {
        id: [54; 16],
        size: Size::Tiny,
        seed: 40101,
    };
    let mut w = VesperWorld::begin_oath(key, [81; 16], 1).unwrap();
    wait(&mut w, 16);
    let mut w = prepare_passage(w, key.seed);
    // Make the Reed spear from the tree and stone collected on the way down.
    let kit = w.roots_frame(5);
    assert_eq!((kit[15], kit[5]), (1, 212));
    assert!(w.roots_use(w.world_session_id, kit[1] as u32, 212));
    let a = w.roots_frame(2)[15];
    assert_eq!(w.roots_frame(31)[1], 1);
    act(&mut w, 146);
    let timber = w.roots.timber;
    walk(&mut w, a);
    wait(&mut w, 110);
    assert_eq!(w.roots_frame(2)[14], 1);
    w = reopen(&w);
    wait(&mut w, 280);
    assert_eq!(w.roots.hearth.hp, 0);
    let dead = w.encode_save();
    w = reopen(&w);
    let state = w.roots_frame(31);
    assert_eq!(&state[..2], &[0x4f415431, 2]);
    assert_eq!(state[2], 0x51515151);
    assert_eq!(state[6], 0x36363636);
    let f = w.roots_frame(3);
    assert_eq!(&f[3..7], &[168, 0, 0, 0]);
    assert!(!w.roots_use(w.world_session_id, f[1] as u32, 160));
    assert!(!w.roots_use(w.world_session_id - 1, f[1] as u32, 168));
    assert_eq!(w.encode_save(), dead);
    check_surveyor_loadout(&dead);
    act(&mut w, 168);
    assert!(!w.roots_use(w.world_session_id, f[1] as u32, 168));
    w = reopen(&w);
    assert_eq!(w.roots_frame(31)[1], 3);
    assert_eq!(w.roots.timber, 0);
    assert_eq!(w.roots_frame(3)[23], timber);
    wait(&mut w, 140);
    w.hearth_damage(100);
    assert_eq!(w.roots_frame(31)[1], 3);
    act(&mut w, 160);
    assert_eq!(reopen(&w).roots_frame(31)[1], 3);
}

fn check_surveyor_loadout(dead: &[u8]) {
    use eidolith::runtime::EidolithRuntime;
    const SPEAR: i32 = 1;
    const PREVIEW: i32 = 0x3000_0000 | SPEAR;
    let mut rt = EidolithRuntime::new(Default::default()).unwrap();
    let sid = rt.vesper_decode(dead).unwrap();
    assert_eq!(rt.presentation_page(31)[1], 2);
    assert_eq!(rt.presentation_page(PREVIEW), [0; 28]);
    assert!(!rt.road_use(sid, rt.presentation_page(7)[1] as u32, 280, SPEAR));
    assert_eq!(rt.vesper_encode(), dead);
    assert!(rt.road_use(sid, rt.presentation_page(3)[1] as u32, 168, 0));
    let mut active = sid;
    for reopened in [false, true] {
        if reopened {
            let save = rt.vesper_encode();
            active = rt.vesper_decode(&save).unwrap();
            assert_eq!(rt.presentation_page(5)[21], SPEAR);
            // Stow the saved spear, then fit that same favorite once more.
            assert!(rt.road_use(active, rt.presentation_page(5)[1] as u32, 214, 0));
        }
        assert_eq!(rt.presentation_page(31)[1], 3);
        assert_eq!(rt.presentation_page(5)[7], 100);
        let revision = rt.presentation_page(7)[1];
        assert_eq!(&rt.presentation_page(PREVIEW)[..2], &[PREVIEW, revision]);
        assert!(rt.road_use(active, revision as u32, 280, SPEAR));
        assert_eq!(rt.presentation_page(5)[21], SPEAR);
    }
}

#[test]
fn signed_tiny_holdout() {
    for seed in [-96714023, -71432969, 81013277, 71922391] {
        passage(seed);
        recovery(seed);
    }
}

#[test]
fn ordinary_pick_wakes_support_before_first_roots_action() {
    let mut w = world(40101);
    let p = w.roots_frame(2);
    let (x, b) = (p[15], p[16]);
    walk(&mut w, x - 1);
    let mut event = 0;
    for y in w.surface(x - 1)..b + 2 {
        event += 1;
        assert!(w.mine(w.world_session_id, event, x - 1, y));
        wait(&mut w, 24);
    }
    assert!(w.mine(w.world_session_id, event + 1, x, b + 1));
    assert_eq!(w.roots_frame(2)[19], 0);
    assert!(w.mine(w.world_session_id, event + 2, x, b));
    assert_eq!(w.roots_frame(2)[17], 3);
    let mut w = reopen(&w);
    wait(&mut w, 300);
    assert_eq!(w.tile(x, b + 1), TILE_EARTH);
    assert_eq!(w.roots_frame(2)[19], 0);
}
