//! An ordinary expedition reaches the assay face without grants, teleporting or test hooks.
use eidolith::{
    genesis::Size, materials::CanonicalMaterial, vesper_world::*, worldforge::WorldKey,
};

fn fixture(hex: &str) -> Vec<u8> {
    let text = hex.split_whitespace().collect::<String>();
    (0..text.len())
        .step_by(2)
        .map(|i| u8::from_str_radix(&text[i..i + 2], 16).unwrap())
        .collect()
}

fn seal(bytes: &mut [u8]) {
    let end = bytes.len() - 4;
    let crc = crc32_ieee(&bytes[..end]);
    bytes[end..].copy_from_slice(&crc.to_be_bytes());
}

fn wait(w: &mut VesperWorld, ticks: i32) {
    for _ in 0..ticks {
        w.step_tick(0., false);
    }
}
fn settle(w: &mut VesperWorld) {
    for _ in 0..90 {
        if w.is_grounded() {
            return;
        }
        wait(w, 1);
    }
    panic!("no footing")
}
fn walk(w: &mut VesperWorld, x: i32) {
    for _ in 0..230 {
        let d = x as f64 + 0.5 - w.x;
        if d.abs() < 0.01 {
            settle(w);
            return;
        }
        w.step_tick((d / 0.11).clamp(-1., 1.), false);
    }
    panic!("blocked on approach to {x}");
}
fn mine(w: &mut VesperWorld, x: i32, y: i32) {
    for _ in 1..=24 {
        wait(w, 1);
        match w.work_mine(w.world_session_id, w.clock_ticks as u64, x, y) {
            MINE_MINED => return,
            MINE_WORKING => (),
            n => panic!("mine {x} {y} rejected: {n}"),
        }
    }
    panic!("mine did not finish")
}
fn act(w: &mut VesperWorld, v: i32) {
    let p = w.roots_frame(1);
    assert!(p[3..7].contains(&v));
    assert!(w.roots_use(w.world_session_id, p[1] as u32, v));
}
fn at_copper(seed: i64) -> (VesperWorld, i32, i32) {
    let key = WorldKey {
        seed,
        size: Size::Tiny,
        id: [35; 16],
    };
    let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
    wait(&mut w, 30);
    let spawn = w.x.floor() as i32;
    let seam = w.roots_frame(4)[21];
    let first = spawn + 4 * (seam - spawn).signum();
    for v in 120..=123 {
        act(&mut w, v);
    }
    for tree in [first, 2 * spawn - first] {
        walk(&mut w, tree);
        for _ in 0..w.roots_frame(1)[19] {
            act(&mut w, 124);
            wait(&mut w, 15);
        }
        wait(&mut w, 30);
        act(&mut w, 125);
        if w.roots.timber >= 4 {
            break;
        }
    }
    walk(&mut w, seam);
    let floor = |w: &VesperWorld| (w.y + 0.72).round() as i32;
    for _ in 0..60 {
        let y = floor(&w);
        if w.roots_frame(98)[1] & (1 << 7) != 0 && y == w.roots_frame(98)[18] {
            break;
        }
        mine(&mut w, seam, y);
        settle(&mut w);
    }
    let y = floor(&w) - 1;
    assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    walk(&mut w, seam - 3);
    (w, seam - 4, y)
}
fn reopen(w: VesperWorld) -> VesperWorld {
    let save = w.encode_save();
    let cold = VesperWorld::decode_save(&save, w.world_session_id + 1).unwrap();
    assert_eq!(save, cold.encode_save());
    cold
}

#[test]
fn filled_copper_stays_stone_on_both_sides_of_save() {
    for (seed, reopen_first) in [(142, false), (12, true), (541, false), (-905, true)] {
        let (mut w, x, y) = at_copper(seed);
        assert_eq!(w.mineral_at(x, y), CanonicalMaterial::CopperOre);
        let edits = w.edit_count();
        let start = w.copper;
        mine(&mut w, x, y);
        assert_eq!(w.copper, start + 1);
        assert_eq!(&w.encode_save()[42..46], &5u32.to_be_bytes());
        if seed == 142 {
            // Frozen before this change at bfafbfba while the vein was still an open hole.
            assert_eq!(
                w.encode_save(),
                fixture(include_str!(
                    "../../../core/src/test/resources/vein_continental_v5.hex"
                ))
            );
        }
        if reopen_first {
            w = reopen(w);
        }
        for cycle in 0..3 {
            wait(&mut w, 1);
            assert_eq!(
                w.place(w.world_session_id, w.clock_ticks as u64, x, y, TILE_STONE),
                PLACE_READY
            );
            assert_eq!(w.edit_count(), edits);
            assert_eq!(w.mineral_at(x, y), CanonicalMaterial::Stone);
            w = reopen(w);
            assert_eq!(w.mineral_at(x, y), CanonicalMaterial::Stone);
            assert_eq!(w.exposed_mineral_hint(x, y), 0);
            assert_eq!(&w.encode_save()[42..46], &6u32.to_be_bytes());
            if seed == 142 && cycle == 0 {
                assert_eq!(
                    w.encode_save(),
                    fixture(include_str!(
                        "../../../core/src/test/resources/vein_continental_v6.hex"
                    ))
                );
            }
            mine(&mut w, x, y);
            assert_eq!(w.copper, start + 1);
            w = reopen(w);
        }
    }
}

#[test]
fn classic_provenance_rejects_even_resealed_bad_records() {
    // Two filled seams and one open seam in the Kotlin portable/save fixture.
    let bytes = fixture(include_str!(
        "../../../core/src/test/resources/vein_classic_v6.hex"
    ));
    let w = VesperWorld::decode_save(&bytes, 1).unwrap();
    assert_eq!(w.encode_save(), bytes);
    assert_eq!(w.edit_count(), 1);
    assert_eq!(w.copper, 3);
    assert_eq!(w.mineral_at(-6, 14), CanonicalMaterial::Stone);
    assert_eq!(w.mineral_at(-5, 47), CanonicalMaterial::Stone);
    assert_eq!(w.mineral_at(-4, 26), CanonicalMaterial::Air);
    for (at, value) in [
        (4, 5),
        (4, 7),
        (57, 1),
        (57, 0x2001_0001),
        (57, 0x0003_2001),
        (12, 296), // all three coordinates also happen to contain ore on this seed
        (65, 296), // journal owner differs from header
        (69, 0xffff_ffff),
        (74, 0),
        (78, 0x0fff_fa8e), // repeated coordinate
        (82, 0x1000_0080), // air, and no longer references the open seam
    ] {
        let mut bad = bytes.clone();
        bad[at..at + 4].copy_from_slice(&u32::to_be_bytes(value));
        seal(&mut bad);
        assert!(VesperWorld::decode_save(&bad, 2).is_err(), "{at} {value}");
    }
    let mut bad = bytes;
    bad[73] = TILE_BEDROCK;
    seal(&mut bad);
    assert!(VesperWorld::decode_save(&bad, 2).is_err());
}

#[test]
fn continental_checks_actual_deposit_and_both_crcs() {
    let bytes = fixture(include_str!(
        "../../../core/src/test/resources/vein_continental_v6.hex"
    ));
    let end = 38 + u32::from_be_bytes(bytes[34..38].try_into().unwrap()) as usize;
    let first_vein = 38 + 85 + 12 * 5;
    for (at, value) in [
        (38 + 4, 7),
        (38 + 57, 12),
        (8, 1), // world ID changed in one envelope only
        (38 + 69, 1),
        (38 + 65, 296),
        (38 + 85, 0x4000_0000),
        (first_vein, 0x2000_1000), // nominally in bounds, but not an ore deposit
        (first_vein, 0x2005_5002), // duplicate
    ] {
        let mut bad = bytes.clone();
        bad[at..at + 4].copy_from_slice(&u32::to_be_bytes(value));
        seal(&mut bad[38..end]);
        seal(&mut bad);
        assert!(VesperWorld::decode_save(&bad, 2).is_err(), "{at} {value}");
    }
    let mut bad = bytes;
    bad[end - 1] ^= 1;
    seal(&mut bad);
    assert!(VesperWorld::decode_save(&bad, 2).is_err());
}
