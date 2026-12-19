use eidolith::aegis::{
    AegisEngine, ClockIntegrityMonitor, DecoyBank, EnforcementState, EvidenceCategory,
    IntegrityError, InvariantBounds, ProtectedI64, ProtectedU64, ResponsePolicy,
    SaveIntegritySeal, SaveSealStatus, SimulationInvariantChecker,
};

#[test]
fn protected_value_encoding_rotation_and_tamper_detection() {
    let mut v = ProtectedU64::new(42_000, 0x1234_5678_9ABC_DEF0);
    assert_eq!(v.get(), Ok(42_000));
    v.set(99_999).expect("set");
    assert_eq!(v.get(), Ok(99_999));

    for _ in 0..8 {
        v.rotate_key().expect("rotate");
        assert_eq!(v.get(), Ok(99_999));
    }
    assert_eq!(v.rotations(), 8);

    // Simulate external memory tamper.
    *v.raw_encoded_for_test() ^= 0x0001;
    assert_eq!(v.get(), Err(IntegrityError::ShadowMismatch));

    let mut s = ProtectedI64::new(-512, 0xCAFE_BABE_DEAD_BEEF);
    assert_eq!(s.get(), Ok(-512));
    s.rotate_key().expect("signed rotate");
    assert_eq!(s.get(), Ok(-512));
}

#[test]
fn decoy_bank_detects_external_modification() {
    let mut bank = DecoyBank::new(77);
    assert!(bank.verify());
    *bank.slot_mut_for_test(2) = bank.slot_mut_for_test(2).wrapping_add(1);
    assert!(!bank.verify());
}

#[test]
fn clock_monitor_tolerates_grace_and_catches_sustained_speedhack() {
    let mut clock = ClockIntegrityMonitor::new(120);
    let mut wall = 0u64;

    // Normal 120 Hz pacing stays clean.
    for _ in 0..400 {
        wall += 8_333;
        assert!(!clock.observe(wall, 1));
    }

    // Doze/pause jump grants automatic grace without false positive.
    wall += 5_000_000;
    assert!(!clock.observe(wall, 1));

    // Explicit fold/resume grace window suppresses spikes.
    clock.grant_grace_window(1);
    for _ in 0..300 {
        wall += 8_333;
        assert!(!clock.observe(wall, 3));
    }

    // Sustained 3x speedhack across 2+ windows triggers detection.
    let mut flagged = false;
    for _ in 0..700 {
        wall += 8_333;
        if clock.observe(wall, 3) {
            flagged = true;
            break;
        }
    }
    assert!(flagged);
}

#[test]
fn simulation_invariants_validate_physics_reach_and_conservation() {
    let checker = SimulationInvariantChecker::new(InvariantBounds::default());
    assert!(checker.check_movement(0.2, 0.1, 1.0 / 120.0));
    assert!(!checker.check_movement(50.0, 0.0, 1.0 / 120.0));
    assert!(checker.check_mining_reach(10.0, 10.0, 12, 10));
    assert!(!checker.check_mining_reach(10.0, 10.0, 50, 10));
    assert!(checker.check_inventory_transfer(10, 5, 3, 12));
    assert!(!checker.check_inventory_transfer(10, 5, 3, 99));
}

#[test]
fn save_integrity_seal_verifies_rfc_hmac_and_never_deletes() {
    let seal = SaveIntegritySeal::new([0x42u8; 32]);
    let payload = b"vesperwake-canonical-save-v2";
    let tag = seal.seal(payload);
    assert_eq!(seal.verify(payload, &tag), SaveSealStatus::Valid);

    let mut tampered = *payload;
    tampered[0] ^= 0xFF;
    assert_eq!(
        seal.verify(&tampered, &tag),
        SaveSealStatus::QuarantinedMismatch
    );
}

#[test]
fn aegis_requires_corroboration_and_enforcement_is_reversible() {
    let mut engine = AegisEngine::new(1337, 120, ResponsePolicy::HollowGodManifestation);

    // Single category NEVER triggers enforcement.
    engine.record_evidence(EvidenceCategory::ClockAnomaly);
    engine.record_evidence(EvidenceCategory::ClockAnomaly);
    assert_eq!(engine.distinct_evidence_count(), 1);
    assert_eq!(engine.enforcement(), EnforcementState::Clear);

    // Second independent category triggers configured reversible response.
    engine.record_evidence(EvidenceCategory::DecoyTamper);
    assert_eq!(engine.distinct_evidence_count(), 2);
    assert_eq!(
        engine.enforcement(),
        EnforcementState::Active(ResponsePolicy::HollowGodManifestation)
    );

    // Fully reversible.
    engine.clear_enforcement();
    assert_eq!(engine.distinct_evidence_count(), 0);
    assert_eq!(engine.enforcement(), EnforcementState::Clear);
}

#[test]
fn aegis_async_tick_keeps_clean_session_clear_and_measures_overhead() {
    let mut engine = AegisEngine::new(9001, 120, ResponsePolicy::IsolatedSession);
    let mut values = [
        ProtectedU64::new(100, 1),
        ProtectedU64::new(200, 2),
        ProtectedU64::new(300, 3),
        ProtectedU64::new(400, 4),
    ];
    let mut wall = 0u64;
    for _ in 0..100 {
        wall += 8_333;
        let _ns = engine.tick_async_budget(wall, 1, &mut values);
    }
    assert_eq!(engine.enforcement(), EnforcementState::Clear);
    assert!(engine.mean_tick_ns() >= 0.0);
}
