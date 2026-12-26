use eidolith::combat::{
    resolve_melee_sweeps, ArmorProfile, CombatEvent, CombatEventBuffer, CombatLocomotion,
    CombatPhase, Combatant, Element, MeleeAttackSpec, StatusKind, StatusReactionKind, WeaponClass,
};
use eidolith::kinetics_v2::{TerrainQuery2D, TileSurface2D};
use std::collections::BTreeSet;

#[derive(Default)]
struct WallTerrain {
    solids: BTreeSet<(i32, i32)>,
}

impl TerrainQuery2D for WallTerrain {
    fn surface(&self, tx: i32, ty: i32) -> TileSurface2D {
        if self.solids.contains(&(tx, ty)) {
            TileSurface2D::Solid
        } else {
            TileSurface2D::Empty
        }
    }
}

#[test]
fn melee_sweep_multi_hit_wall_occlusion_and_locomotion() {
    let terrain = WallTerrain::default();
    let mut events = CombatEventBuffer::new(128);
    let mut player = Combatant::new(1, 0, 0.0, 0.0, 100.0);
    player.locomotion = CombatLocomotion::Flight;
    let e1 = Combatant::new(2, 1, 2.0, 0.2, 60.0);
    let e2 = Combatant::new(3, 1, 1.8, -0.5, 60.0);
    let mut actors = vec![player, e1, e2];

    let spec = MeleeAttackSpec::preset(WeaponClass::Greatsword);
    assert!(actors[0].start_attack(spec, 0.0, &mut events, 0));
    for tick in 1..=30 {
        for a in &mut actors {
            a.tick(&mut events, tick);
        }
        resolve_melee_sweeps(&mut actors, &terrain, 42, tick, &mut events);
    }
    let hits: Vec<u32> = events
        .as_slice()
        .iter()
        .filter_map(|e| match e {
            CombatEvent::HitLanded { target_id, .. } => Some(*target_id),
            _ => None,
        })
        .collect();
    assert_eq!(hits.len(), 2, "each enemy must be hit exactly once: {hits:?}");

    // Wall blocks melee swing
    let mut wall = WallTerrain::default();
    wall.solids.insert((1, 0));
    events.clear();
    actors[0].phase = CombatPhase::Idle;
    actors[0].active_attack = None;
    assert!(actors[0].start_attack(spec, 0.0, &mut events, 40));
    for tick in 41..=70 {
        for a in &mut actors {
            a.tick(&mut events, tick);
        }
        resolve_melee_sweeps(&mut actors, &wall, 42, tick, &mut events);
    }
    assert!(events
        .as_slice()
        .iter()
        .any(|e| matches!(e, CombatEvent::BlockedByTerrain { .. })));
}

#[test]
fn parry_counter_stagger_and_elemental_synergies() {
    let terrain = WallTerrain::default();
    let mut events = CombatEventBuffer::new(128);
    let mut defender = Combatant::new(10, 0, 0.0, 0.0, 100.0);
    defender.guard.raise(0.0, 12);
    let mut enemy = Combatant::new(20, 1, 1.8, 0.0, 120.0);
    enemy.armor = ArmorProfile {
        flat_armor: 4.0,
        resist_pct: [0.0; Element::COUNT],
    };
    let mut actors = vec![defender, enemy];

    // Enemy attacks straight into player's parry window
    let e_spec = MeleeAttackSpec::preset(WeaponClass::Blade);
    actors[1].start_attack(e_spec, core::f32::consts::PI, &mut events, 0);
    for tick in 1..=20 {
        for a in &mut actors {
            a.tick(&mut events, tick);
        }
        resolve_melee_sweeps(&mut actors, &terrain, 7, tick, &mut events);
    }
    assert!(events
        .as_slice()
        .iter()
        .any(|e| matches!(e, CombatEvent::ParrySucceeded { .. })));
    assert!(actors[0].guard.counter_ready_ticks > 0);

    // Wet + Lightning = Conduct reaction
    let mut lightning_spec = MeleeAttackSpec::preset(WeaponClass::Spear);
    lightning_spec.element = Element::Lightning;
    actors[1].apply_status(StatusKind::Wet, 200, 1.0, &mut events, 25);
    actors[0].phase = CombatPhase::Idle;
    actors[0].active_attack = None;
    actors[0].start_attack(lightning_spec, 0.0, &mut events, 26);
    for tick in 27..=50 {
        for a in &mut actors {
            a.tick(&mut events, tick);
        }
        resolve_melee_sweeps(&mut actors, &terrain, 7, tick, &mut events);
    }
    assert!(events.as_slice().iter().any(|e| matches!(
        e,
        CombatEvent::StatusReaction {
            reaction: StatusReactionKind::Conduct,
            ..
        }
    )));
}
