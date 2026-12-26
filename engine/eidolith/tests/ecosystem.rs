use eidolith::ecosystem::{
    EcoEntityDesc, EcosystemWorld2D, LocomotionKind, NoiseImpulse, RegionEcologyLedger, SimTier,
    SpeciesRole,
};
use eidolith::kinetics_v2::{FluidSample2D, TerrainQuery2D, TileSurface2D};
use std::collections::BTreeSet;

#[derive(Default)]
struct EcoTerrain {
    walls: BTreeSet<(i32, i32)>,
    water: BTreeSet<(i32, i32)>,
}

impl TerrainQuery2D for EcoTerrain {
    fn surface(&self, tx: i32, ty: i32) -> TileSurface2D {
        if self.walls.contains(&(tx, ty)) {
            TileSurface2D::Solid
        } else {
            TileSurface2D::Empty
        }
    }

    fn fluid(&self, tx: i32, ty: i32) -> Option<FluidSample2D> {
        if self.water.contains(&(tx, ty)) {
            Some(FluidSample2D::water())
        } else {
            None
        }
    }
}

#[test]
fn tiered_ecosystem_1000_entities_and_hearing_vision() {
    let terrain = EcoTerrain::default();
    let mut eco = EcosystemWorld2D::new(1024, 256);
    for i in 0..1000u32 {
        let dist = match i % 4 {
            0 => 10.0,
            1 => 60.0,
            2 => 150.0,
            _ => 300.0,
        };
        eco.spawn(EcoEntityDesc {
            id: 100 + i,
            species_id: (i % 40) as u16,
            faction: 1,
            pack_id: (i / 4) as u16 + 1,
            role: if i % 5 == 0 {
                SpeciesRole::Prey
            } else {
                SpeciesRole::PackHunter
            },
            locomotion: match i % 6 {
                0 => LocomotionKind::Ground,
                1 => LocomotionKind::Flight,
                2 => LocomotionKind::Aquatic,
                3 => LocomotionKind::Burrow,
                4 => LocomotionKind::Climb,
                _ => LocomotionKind::LargeBoss,
            },
            x: dist,
            y: 0.0,
            hp: 40.0,
            max_hp: 40.0,
            move_speed: 4.5,
            vision_range: 18.0,
            vision_half_arc_cos: 0.25,
            hearing_range: 14.0,
            attack_range: 2.0,
            territory_radius: 16.0,
        });
    }
    eco.ledgers.push(RegionEcologyLedger {
        region_x: 10,
        region_y: 0,
        prey_biomass: 80.0,
        predator_biomass: 15.0,
        alerts: 0,
        migrations: 0,
    });

    let noise = [NoiseImpulse {
        x: 0.0,
        y: 0.0,
        loudness: 1.5,
        source_id: 1,
        faction: 0,
    }];
    for _ in 0..60 {
        eco.step(1.0 / 60.0, 0.0, 0.0, 1, 0, &noise, &terrain);
    }
    let tiers = eco.tier_counts();
    assert_eq!(tiers.iter().sum::<usize>(), 1000);
    assert!(tiers[SimTier::Near as usize] > 100);
    assert!(tiers[SimTier::Background as usize] > 100);
    assert!(eco.path_queue.last_expansions <= 256);
    assert!(eco.ledgers[0].prey_biomass != 80.0);
}
