// SPDX-License-Identifier: Apache-2.0
//! Fixed VSPR bytes earned by the Android highbough commands through
//! desktop JNI. These must stay independent of the current save writer.
//! Nightjar (fcbd3f69) at HighboughJourney's roost callback, then Swoop
//! (2266f114) at afterStrike. Both use the disposable Tiny 21 world.
//! Export from the named source revisions, never from a player's device.
use eidolith::vesper_world::{VesperWorld, TILE_LUMEN};

fn retained(bytes: &[u8], timber: i32) -> VesperWorld {
    let world = VesperWorld::decode_save(bytes, 6701).expect("historical Moonfir save");
    assert_eq!(world.encode_save(), bytes);
    let key = world.continental_key().unwrap();
    assert_eq!((key.seed, key.id), (21, [0x21; 16]));
    let map = world.roots_frame(119);
    assert_eq!(map[24] & 1, 1, "Moonfir was discovered");
    assert_eq!(world.tile(-20, -13), TILE_LUMEN);
    let grove = world.roots_frame(1);
    assert_eq!((grove[8], grove[25]), (timber, 2));
    assert_eq!(world.inventory, [0; 6]);
    assert_eq!(world.roots_frame(125)[20], 0, "an old lamp is not a lift");
    world
}

#[test]
fn a_nightjar_save_keeps_its_discovery_replant_and_flight() {
    let mut w = retained(include_bytes!("fixtures/nightjar-44.vspr"), 24);
    assert!((w.x + 21.5).abs() < 0.05 && w.is_grounded());
    // The grove page reports the tree at hand. At the saved position
    // this is the old trunk. Walk to the seedling on a separate replay.
    assert_eq!(w.roots_frame(1)[15], -22);
    let mut orchard = w.clone();
    for _ in 0..60 {
        let distance = -18.5 - orchard.x;
        if distance.abs() < 0.05 {
            break;
        }
        orchard.step_tick((distance / 0.11).clamp(-1., 1.), false);
    }
    let fir = orchard.roots_frame(1);
    assert_eq!((fir[15], fir[17]), (-19, 1));
    w.step_tick(0., true);
    for _ in 0..15 {
        w.step_tick(0., false);
    }
    w.step_tick(0., true);
    assert_eq!(w.roots_frame(125)[6], 2);
    let after = retained(&w.encode_save(), 24);
    assert_eq!(after.continental_key(), w.continental_key());
    assert_eq!(after.roots_frame(119), w.roots_frame(119));
}

#[test]
fn swoop_retains_paid_spear_without_replaying_impact() {
    let mut w = retained(include_bytes!("fixtures/swoop-45.vspr"), 23);
    assert!(!w.is_grounded() && (-48.0..-44.0).contains(&w.x));
    assert_eq!(w.roots_frame(5)[21], 1);
    assert_eq!(w.roots_frame(125)[11], 0);
    w.step_tick(0., true);
    assert_eq!(w.roots_frame(125)[6], 2);
    let after = retained(&w.encode_save(), 23);
    assert_eq!(after.roots_frame(5)[21], 1);
    assert_eq!(after.roots_frame(125)[11], 0);
}
