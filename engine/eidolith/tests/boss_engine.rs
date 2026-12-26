use eidolith::boss_engine::{
    BossActionState, BossActor2D, BossAttackSpec, BossEvent, BossPart, BossPartKind, BossRigKind,
    PhaseSpec,
};
use eidolith::combat::Element;
use eidolith::projectiles::{ProjectileFormation, ProjectileKind};

#[test]
fn segmented_wyrm_connected_chain_and_phase_transition() {
    let phases = vec![
        PhaseSpec {
            phase_index: 0,
            hp_ratio_threshold: 1.0,
            speed_mult: 1.0,
            cooldown_mult: 1.0,
            enraged: false,
            attack_mask: 0b011,
        },
        PhaseSpec {
            phase_index: 1,
            hp_ratio_threshold: 0.5,
            speed_mult: 1.35,
            cooldown_mult: 0.75,
            enraged: true,
            attack_mask: 0b111,
        },
    ];
    let attacks = vec![
        BossAttackSpec {
            id: 0,
            min_range: 0.0,
            max_range: 20.0,
            telegraph_ticks: 24,
            active_ticks: 8,
            recovery_opening_ticks: 30,
            element: Element::Void,
            formation: ProjectileFormation::RadialBurst {
                count: 8,
                speed: 10.0,
                phase_rad: 0.0,
            },
            projectile_kind: ProjectileKind::BossPatternOrb,
            summons_count: 2,
            arena_hazard_code: 1,
        },
    ];
    let mut boss = BossActor2D::new(77, BossRigKind::SubterraneanSpline, 0.0, 0.0, 200.0, phases, attacks);
    boss.add_part(BossPart {
        id: 1,
        kind: BossPartKind::ArmorPlate,
        offset_x: 0.0,
        offset_y: 0.0,
        world_x: 0.0,
        world_y: 0.0,
        half_w: 1.0,
        half_h: 1.0,
        hp: 40.0,
        max_hp: 40.0,
        armor_flat: 2.0,
        damage_mult: 1.0,
        parent_guard_part: None,
        disables_attack_mask: 0b001,
        segment_index: Some(0),
        broken: false,
    });
    boss.add_part(BossPart {
        id: 2,
        kind: BossPartKind::CoreWeakPoint,
        offset_x: 0.0,
        offset_y: 0.0,
        world_x: 0.0,
        world_y: 0.0,
        half_w: 0.8,
        half_h: 0.8,
        hp: 200.0,
        max_hp: 200.0,
        armor_flat: 0.0,
        damage_mult: 1.5,
        parent_guard_part: Some(1),
        disables_attack_mask: 0,
        segment_index: Some(2),
        broken: false,
    });

    // Advance boss rig & confirm connected spacing
    for _ in 0..80 {
        boss.step(1.0 / 60.0, 12.0, -2.0, false);
    }
    let chain = boss.chain.as_ref().unwrap();
    for i in 1..chain.segment_count {
        let dx = chain.seg_x[i] - chain.seg_x[i - 1];
        let dy = chain.seg_y[i] - chain.seg_y[i - 1];
        let d = (dx * dx + dy * dy).sqrt();
        assert!((d - chain.spacing).abs() < 0.05, "segment gap broken: {d}");
    }

    // Protected weak point deals reduced damage before armor breaks
    let reduced = boss.damage_part(2, 20.0);
    assert!(reduced < 15.0);

    // Break armor plate -> stagger opening & disabled mask
    let _ = boss.damage_part(1, 60.0);
    assert!(boss.events.iter().any(|e| matches!(e, BossEvent::PartBroken { part_id: 1, .. })));
    assert_eq!(boss.action_state, BossActionState::Staggered);
    assert!((boss.disabled_attack_mask & 0b001) != 0);

    // Trigger enraged phase 2
    let _ = boss.damage_part(2, 60.0);
    assert!(boss.enraged);
    assert_eq!(boss.current_phase, 1);
}
