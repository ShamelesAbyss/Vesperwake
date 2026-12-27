// SPDX-License-Identifier: Apache-2.0
//! Real patrol strikes on the path between Lantern Supper and Vitrial Road.
use super::{EcologyState, ProjectileEvent, ProjectileKind, VesperWorld};
use crate::{
    genesis::Size,
    runtime::EidolithRuntime,
    vesper_world::{PLACE_READY, TILE_EARTH, TILE_LUMEN, TILE_MOSS},
    worldforge::WorldKey,
};

#[test]
fn the_patrol_checks_the_prismway_at_impact_without_stacking_armor() {
    // The bank walk is covered by the Horizon tests. Start at the two
    // real posts with supplies, then replay one save for every defense.
    let key = WorldKey {
        seed: -55,
        size: Size::Tiny,
        id: [35; 16],
    };
    let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
    w.inventory[TILE_LUMEN as usize] = 3;
    w.inventory[TILE_EARTH as usize] = 1;
    w.inventory[TILE_MOSS as usize] = 1;
    w.x = 15.5;
    w.y = 5.279;
    w.step_tick(0., false);
    assert_eq!(w.place(1, 1, 13, 2, TILE_LUMEN), PLACE_READY);
    w.x = 25.5;
    w.step_tick(0., false);
    let save = w.encode_save();

    let mut first: Option<(i32, u32)> = None;
    for (lit, armor, ward, shade, loss) in [
        (false, false, false, false, 2),
        (true, false, false, false, 1),
        (false, true, false, false, 1),
        (true, true, false, false, 1),
        (true, false, true, false, 0),
        (true, false, false, true, 2),
    ] {
        let mut g = EidolithRuntime::new(Default::default()).unwrap();
        let sid = g.vesper_decode(&save).unwrap();
        let posts = (1 << 3) | (1 << 8);
        assert_eq!(g.vesper().roots_frame(98)[1] & posts, posts);
        if lit {
            assert_eq!(g.vesper_place(sid, 2, 27, 2, TILE_LUMEN), PLACE_READY);
        }
        if armor {
            g.vesper_mut().roots.timber = 1;
            for (page, verb) in [(7, 236), (5, 212), (5, 213)] {
                let rev = g.vesper().roots_frame(page)[1] as u32;
                assert!(g.road_use(sid, rev, verb, 0));
            }
        }
        assert_eq!(g.vesper().roots_frame(5)[23], i32::from(armor));
        if ward {
            let rev = g.vesper().wild_frame()[10] as u32;
            assert!(g.road_use(sid, rev, 261, 0));
        }
        let rev = g.vesper().wild_frame()[10] as u32;
        assert!(g.road_use(sid, rev, 258, (-95i32) & 65535));
        let health = g.vesper().roots.hearth.hp;
        let mut warned = false;
        let mut fired = false;
        let mut hit = None;
        for tick in 1..=300 {
            g.vesper_step_tick(0., false);
            let w = g.vesper();
            let patrol = w.leviathan.get().unwrap();
            warned |= patrol.ecosystem.state.contains(&EcologyState::Telegraph);
            if let Some(owner) = patrol.projectiles.events.iter().find_map(|e| match e {
                ProjectileEvent::HitTarget {
                    target_id: 1,
                    kind: ProjectileKind::EnemyProjectile,
                    owner_id,
                    ..
                } => Some(*owner_id),
                _ => None,
            }) {
                assert!(warned && fired);
                assert_eq!(w.prismway_guard(), lit && !shade);
                assert_eq!(health - w.roots.hearth.hp, loss);
                hit = Some((tick, owner));
                break;
            }
            assert_eq!(w.roots.hearth.hp, health);
            if !fired && patrol.projectiles.active_count() > 0 {
                assert!(warned);
                assert_eq!(w.prismway_guard(), lit);
                fired = true;
            }
            // Earlier volleys can miss. Block only the light, one tick before
            // the control volley connects, while the projectile is in flight.
            if shade && first.is_some_and(|(impact, _)| tick + 1 == impact) {
                assert!(patrol.projectiles.active_count() > 0 && w.prismway_guard());
                assert_eq!(g.vesper_place(sid, 3, 24, 2, TILE_EARTH), PLACE_READY);
                assert_eq!(g.vesper().roots_frame(119)[2] & posts, posts);
            }
        }
        let strike = hit.expect("no patrol contact on the Vitrial bank");
        assert_eq!(*first.get_or_insert(strike), strike);
    }
}
