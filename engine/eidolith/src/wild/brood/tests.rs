use super::*;
use crate::{genesis::Size, vesper_world::MINE_MINED, worldforge::watershed::ForgeConfig};
mod refuge;
mod visits;
fn begin(seed: i64, cfg: ForgeConfig) -> VesperWorld {
    VesperWorld::begin_forged(
        WorldKey {
            seed,
            size: Size::Tiny,
            id: [6; 16],
        },
        1,
        cfg,
    )
    .unwrap()
}
fn route(w: &mut VesperWorld, tick: u64) {
    let x = w.x.floor() as i32;
    if tick % 12 == 0 && w.inventory[1] < 2 {
        for dx in [-3, -2, -1, 2, 3, 1] {
            let (u, y) = (x + dx, w.surface(x + dx));
            if w.tile(u, y) == TILE_MOSS
                && w.reachable(u, y)
                && w.work_mine(1, tick, u, y) == MINE_MINED
            {
                break;
            }
        }
    }
    w.step_tick(
        if tick < 180 { 0. } else { 1. },
        tick >= 180 && tick % 48 == 0,
    );
}

fn ready(seed: i64, ticks: u64) -> VesperWorld {
    let mut w = begin(seed, ForgeConfig::default());
    for tick in 1..=ticks {
        route(&mut w, tick);
    }
    let p = w.roots_frame(106);
    assert_eq!(&p[2..7], &[4, 273, 2, 2, 26], "seed {seed}, {p:?}");
    w
}
fn pose(w: &VesperWorld) -> usize {
    let p = w.roots_frame(106);
    let mut count = 0;
    for page in 0..5 {
        for row in w.wildlife_page(page)[1..].chunks_exact(9) {
            if row[5] & 0x10000 == 0 {
                continue;
            }
            assert!(matches!(row[5], 0x10000 | 0x10001));
            assert_eq!(
                [row[0], row[1], row[2], row[7], row[8]],
                [p[6], p[16], p[17], p[10], p[11]]
            );
            count += 1;
        }
    }
    count
}

#[test]
fn paid_moss_real_parents_and_one_returning_offspring() {
    for (seed, ticks, drives) in [
        (11, 225, [1, 5, 3]),
        (50, 348, [1, 1, 1]),
        (142, 861, [1, 3, 2]),
        (-29, 366, [2, 4, 3]),
    ] {
        let mut w = ready(seed, ticks);
        let before = w.encode_save();
        let p = w.roots_frame(106);
        assert_eq!(pose(&w), 0);
        assert_eq!(&p[7..9], &drives[..2]);
        for root in [(p[12], p[13]), (p[14], p[15])] {
            assert!(w
                .herd()
                .any(|v| v.root == root && v.kind == p[6] && v.actor.awake && v.variant != YOUNG));
        }
        assert_ne!(&p[12..14], &p[14..16]);
        for _ in 0..30 {
            assert_eq!(w.roots_frame(106), p);
        }
        assert_eq!(w.encode_save(), before);
        assert!(w.roots_use(1, p[1] as u32, 273));
        let q = w.roots_frame(106);
        assert_eq!(&q[2..6], &[5, 0, 0, 2]);
        assert_eq!(&q[7..10], &drives);
        assert_eq!(pose(&w), 1);
        let bytes = w.encode_save();
        assert!(!w.roots_use(1, p[1] as u32, 273));
        assert_eq!(w.encode_save(), bytes);
        let mut reopened = VesperWorld::decode_save(&bytes, 9).unwrap();
        assert_eq!(reopened.encode_save(), bytes);
        assert_eq!(reopened.roots_frame(106)[2], 6);
        let mut moved = false;
        let approach = (q[10] as f64 + 0.5 - reopened.x).signum();
        for n in 0..210 {
            // Some nurseries contain a live sprig. Walk up to the feeding
            // animal to make even a stationary grazer react to the player.
            reopened.step_tick(if (30..66).contains(&n) { approach } else { 0. }, false);
            let r = reopened.roots_frame(106);
            assert!(pose(&reopened) <= 1);
            if r[2] == 5 {
                assert_eq!(&r[7..16], &q[7..16]);
                let young = reopened.herd().find(|v| v.variant == YOUNG).unwrap();
                assert_eq!(i32::from(young.grazing.drive), drives[2]);
                moved |= r[16] != q[16];
            }
        }
        assert_eq!(pose(&reopened), 1);
        assert_eq!(reopened.roots_frame(106)[18], 210);
        assert!(moved);
        println!(
            "seed {seed} t {ticks} cuts {:?} nursery {:?} drives {drives:?}",
            w.edits,
            &q[10..12]
        );
    }
}

#[test]
fn stale_blocked_and_unfunded_offers_are_free() {
    let w = ready(11, 225);
    let p = w.roots_frame(106);
    let rev = p[1] as u32;
    let reject = |mut world: VesperWorld| {
        let bytes = world.encode_save();
        assert!(!world.roots_command(2, rev, 273, 0));
        assert!(!world.roots_command(1, rev, 273, 1));
        assert!(!world.roots_use(1, rev, 273));
        assert_eq!(bytes, world.encode_save());
    };
    let mut changed = w.clone();
    changed.inventory[1] = 1;
    assert_eq!(changed.roots_frame(106)[2], 3);
    reject(changed);
    let mut changed = w.clone();
    changed.inventory[1] = 273;
    reject(changed);
    let mut changed = w.clone();
    let (x, y) = (p[10], p[11]);
    assert!(changed.change_tile(x, y - 1, 3));
    reject(changed);
    let mut changed = w.clone();
    changed.step_tick(1., false);
    reject(changed);
    let mut changed = w.clone();
    changed.disturb(p[12], p[13]);
    reject(changed);
    let mut changed = w.clone();
    changed.qa_force_reject_edits = true;
    reject(changed);
    let mut still = w.clone();
    let mut stable = 0;
    for _ in 0..60 {
        still.step_tick(0., false);
        if still.roots_frame(106) != p {
            break;
        }
        stable += 1;
    }
    assert_eq!(stable, 60);
}

#[test]
fn excavating_the_nursery_does_not_break_reopen() {
    let mut w = ready(11, 225);
    let p = w.roots_frame(106);
    assert!(w.roots_use(1, p[1] as u32, 273));
    // The moss is one cell below the offer's air target. Approach until
    // its centre is in reach of the ordinary mining command.
    for _ in 0..4 {
        w.step_tick(1., false);
    }
    assert_eq!(w.work_mine(1, 230, p[10], p[11]), MINE_MINED);
    let bytes = w.encode_save();
    let mut reopened = VesperWorld::decode_save(&bytes, 12).unwrap();
    assert_eq!(reopened.encode_save(), bytes);
    for _ in 0..90 {
        reopened.step_tick(0., false);
    }
    assert_eq!(reopened.roots_frame(106)[2], 6);
    assert_eq!(pose(&reopened), 0);
}

#[test]
fn empty_legacy_hearth_gets_its_first_anchor_only_on_payment() {
    // RRT1 can carry active Roots and an empty Hearth section. Start from
    // exactly those accepted bytes, without a stored spawn or ownership.
    let mut legacy = begin(11, ForgeConfig::default());
    legacy.roots.active = true;
    legacy.roots.hearth = Default::default();
    let bytes = legacy.encode_save();
    let mut w = VesperWorld::decode_save(&bytes, 1).unwrap();
    assert_eq!(w.encode_save(), bytes);
    for tick in 1..=225 {
        route(&mut w, tick);
    }
    let page = w.roots_frame(106);
    assert_eq!(page[3], 273);
    assert!(w.roots.hearth.encode().is_empty());
    assert!(w.roots_use(1, page[1] as u32, 273));
    let paid = w.encode_save();
    let resumed = VesperWorld::decode_save(&paid, 3).unwrap();
    assert_eq!(resumed.encode_save(), paid);
    assert_eq!(resumed.roots_frame(106)[2], 6);
}

#[test]
fn optional_record_is_world_bound_and_not_a_legacy_migration() {
    use crate::vesper_world::crc32_ieee;
    let key = WorldKey {
        seed: 11,
        id: [6; 16],
        size: Size::Tiny,
    };
    for before in [
        VesperWorld::begin(11, 1),
        VesperWorld::begin_continental_versioned(key, COSMO_RIVER, 1).unwrap(),
    ] {
        assert_eq!(before.roots_frame(106), [0; 28]);
        let bytes = before.encode_save();
        assert_eq!(
            VesperWorld::decode_save(&bytes, 9).unwrap().encode_save(),
            bytes
        );
    }
    let mut config = ForgeConfig::default();
    config.0[23] = 1;
    let mut w = VesperWorld::begin_forged_oath(key, [9; 16], 1, config).unwrap();
    for n in 1..=225 {
        route(&mut w, n);
    }
    let p = w.roots_frame(106);
    let old = w.encode_save();
    assert_eq!(old[33], b'F');
    assert!(old.windows(4).any(|v| v == b"HRT2"));
    assert!(!old.windows(4).any(|v| v == b"BRD1"));
    assert_eq!(
        VesperWorld::decode_save(&old, 3).unwrap().encode_save(),
        old
    );
    assert!(w.roots_use(1, p[1] as u32, 273));
    let valid = w.encode_save();
    assert_eq!(valid.len(), old.len() + Family::BYTES);
    let opened = VesperWorld::decode_save(&valid, 3).unwrap();
    assert_eq!(opened.encode_save(), valid);
    assert_eq!(opened.roots_frame(31), w.roots_frame(31));
    let start = valid.windows(4).position(|v| v == b"BRD1").unwrap();
    let hearth = w.roots.hearth.encode();
    let mut layered = hearth[..Family::BYTES].to_vec();
    layered.extend(b"FIR1\x00\x01\x00\x01VLT1\x00\x02\xff\xf8\x00\x03");
    layered.extend(&hearth[Family::BYTES..]);
    let decoded = crate::hearth::Hearth::decode_for(&layered, Some(512), 64).unwrap();
    assert_eq!(decoded.encode(), layered);
    for end in 1..hearth.len() {
        assert!(crate::hearth::Hearth::decode_for(&hearth[..end], Some(512), 64).is_err());
    }
    let mut duplicate = hearth[..Family::BYTES].to_vec();
    duplicate.extend(&hearth);
    assert!(crate::hearth::Hearth::decode_for(&duplicate, Some(512), 64).is_err());
    let corrupt = |offset: usize, damage: &[u8], repair_inner: bool| {
        let mut bad = valid.clone();
        bad[start + offset..start + offset + damage.len()].copy_from_slice(damage);
        if repair_inner {
            let c = crc32_ieee(&bad[start..start + 88]);
            bad[start + 88..start + 92].copy_from_slice(&c.to_be_bytes());
        }
        let end = bad.len() - 4;
        let c = crc32_ieee(&bad[..end]);
        bad[end..].copy_from_slice(&c.to_be_bytes());
        assert!(
            VesperWorld::decode_save(&bad, 10).is_err(),
            "bad offset {offset}"
        );
    };
    corrupt(3, b"2", true);
    corrupt(4, &[u8::MAX], true);
    corrupt(5, &[27], true);
    corrupt(6, &[0], true);
    corrupt(7, &[6], true);
    corrupt(8, &[9; 16], true);
    corrupt(24, &12i64.to_be_bytes(), true);
    corrupt(32, &[1], true);
    corrupt(56, &226i64.to_be_bytes(), true);
    corrupt(56, &224i64.to_be_bytes(), false);
    corrupt(64, &i32::MIN.to_be_bytes(), true);
    corrupt(72, &valid[start + 64..start + 72], true);
    corrupt(80, &valid[start + 64..start + 72], true);
    corrupt(84, &i32::MAX.to_be_bytes(), true);
}
