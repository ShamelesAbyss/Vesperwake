// SPDX-License-Identifier: Apache-2.0
//! WAY1 publishes the same variant a visitor saw in the local HZN1 skyline.
//! The durable record remains a nine-bit discovery mask, never a second atlas.
use super::{hike, VesperWorld, TILE_LUMEN};
use crate::{genesis::Size, worldforge::WorldKey};

const VELLUM: i32 = 1 << 29;
const NET: i32 = 1 << 4;

fn journal(w: &VesperWorld) -> [i32; 28] {
    let save = w.encode_save();
    let page = w.roots_frame(98);
    assert_eq!(page[0], 0x57415931);
    let mut allowed = if page[1] == 0 { 0 } else { VELLUM };
    let sky = w.roots_frame(119);
    for slot in 0..9 {
        let lane = 7 << (3 * slot);
        if page[1] & (1 << slot) == 0 {
            assert_eq!(&page[3 + 2 * slot..5 + 2 * slot], &[0, 0]);
        } else {
            allowed |= lane;
            if sky[1] & (1 << slot) != 0 {
                assert_eq!(page[21] & lane, sky[3] & lane);
            }
        }
    }
    assert_eq!(page[21] & !allowed, 0);
    assert_eq!(page[21] & VELLUM, allowed & VELLUM);
    assert_eq!(&page[22..], &[0; 6]);
    let tag = save.len() - 12;
    assert_eq!(&save[tag..tag + 4], b"WAY1");
    assert_eq!(&save[tag + 4..tag + 8], &page[1].to_be_bytes());
    assert_eq!(w.encode_save(), save);
    assert_eq!(hike::reopen(w).roots_frame(98), page);
    page
}

#[test]
fn classic_and_pre_atlas_profiles_never_advertise_a_journal() {
    let key = WorldKey {
        seed: 142,
        size: Size::Tiny,
        id: [35; 16],
    };
    let classic = VesperWorld::new(key.seed, 1);
    let original =
        (1..=4).map(|version| VesperWorld::begin_continental_versioned(key, version, 1).unwrap());
    for w in std::iter::once(classic).chain(original) {
        assert_eq!(w.roots_frame(98), [0; 28]);
        assert_eq!(hike::reopen(&w).roots_frame(98), [0; 28]);
    }
}

#[test]
fn every_discovery_mask_redacts_non_contiguous_unseen_slots() {
    // Exercise the projection in isolation, including sparse combinations
    // impossible to visit directly on one walk. No state is added to a save.
    let mut w = hike::landing(-716_092_311);
    w.roots.discoveries = 511;
    let full = w.roots_frame(98);
    for mask in 0..512 {
        w.roots.discoveries = mask;
        let mut expected = full;
        expected[1] = mask as i32;
        if full[2] > 0 && mask & (1 << (full[2] - 1)) == 0 {
            expected[2] = 0;
        }
        if mask == 0 {
            expected[21] = 0;
        }
        for slot in 0..9 {
            if mask & (1 << slot) == 0 {
                expected[3 + 2 * slot..5 + 2 * slot].fill(0);
                expected[21] &= !(7 << (3 * slot));
            }
        }
        assert_eq!(w.roots_frame(98), expected, "mask {mask:09b}");
    }
}

fn fish(w: &mut VesperWorld, verb: i32) {
    let p = w.roots_frame(3);
    assert!(p[3..7].contains(&verb));
    assert!(w.roots_use(w.world_session_id, p[1] as u32, verb));
}

#[test]
fn paid_net_keeps_its_skyline_variant_beyond_view_and_after_return() {
    // Captured before WAY1 acquired the optional word. The third Net
    // genuinely has variant zero, distinct from the empty journal.
    for (seed, bank, variant) in [(-33, -384, 5), (83, 384, 2), (115, -384, 0)] {
        let mut w = hike::landing(seed);
        for _ in 0..30 {
            w.step_tick(0., false);
        }
        assert_eq!(&journal(&w)[1..], &[0; 27]);
        let sky = w.roots_frame(119);
        assert_eq!(sky[1] & NET, NET);
        assert_eq!((sky[3] >> 12) & 7, variant);
        let bait = w.x.floor() as i32 - i32::signum(bank);
        let floor = hike::floor(&w);
        hike::pick(&mut w, bait, floor);
        if seed == -33 {
            // Two Earth steps for the return via the ledges at -268 and
            // -288. A bare pick cannot cut the ore beside the second ledge.
            hike::pick(&mut w, bait, floor + 1);
            hike::pick(&mut w, bait + 1, floor);
            hike::pick(&mut w, bait + 1, floor + 1);
            assert_eq!(w.inventory[2], 2);
        }
        hike::walk(&mut w, bank);
        let seen = journal(&w);
        assert_eq!(&seen[11..13], &[bank, 8]);
        assert_eq!(seen[21], VELLUM | (variant << 12));
        fish(&mut w, 169);
        for _ in 0..120 {
            w.step_tick(0., false);
        }
        fish(&mut w, 174);
        assert_eq!(w.inventory[4], 2);
        let socket = bank + if sky[22] & NET == 0 { -2 } else { 2 };
        hike::build(&mut w, socket, 4, TILE_LUMEN);
        assert_eq!(w.inventory[4], 1);
        assert_eq!(w.roots_frame(119)[2] & NET, NET);
        assert_eq!(journal(&w), seen);

        hike::walk(&mut w, bank - 129 * bank.signum());
        assert_eq!(w.roots_frame(119)[1] & NET, 0);
        let away = journal(&w);
        assert_eq!(&away[11..13], &[bank, 8]);
        assert_eq!((away[21] >> 12) & 7, variant);
        let mut back = hike::reopen(&w);
        hike::walk(&mut back, bank);
        assert_eq!(back.roots_frame(119)[2] & NET, NET);
        hike::pick(&mut back, socket, 4);
        assert_eq!(back.inventory[4], 2);
        assert_eq!((journal(&back)[21] >> 12) & 7, variant);
    }
}
