use eidolith::nexus::{
    CapabilityFlags, CapabilityRegistry, NexusEngine, NexusError, NexusLifecycleState,
    NexusSettingsV1, CAP_AEGIS, CAP_ALL_AION, CAP_ATLAS, CAP_CHRONOS, CAP_GENESIS, CAP_LUMEN_II,
    CAP_NEXUS, CAP_ORACLE, NEXUS_MODE_HEADLESS_STRICT, NEXUS_MODE_SERIAL_ONLY,
    NEXUS_SETTINGS_VERSION,
};
use std::thread;

#[test]
fn nexus_capability_dependencies_validation_and_invalid_combos() {
    let compiled = CapabilityRegistry::compiled_capabilities();
    assert!(compiled.contains(CAP_NEXUS));
    assert_eq!(compiled.contains(CAP_ORACLE), cfg!(feature = "oracle-diagnostics"));
    assert_eq!(compiled.contains(CAP_LUMEN_II), cfg!(feature = "lumen-render"));

    // Missing transitive dependency rejected explicitly (or unavailable if not compiled).
    let err = CapabilityRegistry::validate_selection(CapabilityFlags(CAP_GENESIS), 0).unwrap_err();
    if compiled.contains(CAP_GENESIS) {
        assert!(matches!(err, NexusError::MissingDependency { capability: CAP_GENESIS, .. }));
    } else {
        assert_eq!(err, NexusError::CapabilityUnavailable(CAP_GENESIS));
    }

    // Dependency resolver expands full closure when compiled.
    if compiled.contains(CAP_GENESIS) {
        let resolved = CapabilityRegistry::resolve_dependencies(CapabilityFlags(CAP_GENESIS)).unwrap();
        assert!(resolved.contains(CAP_CHRONOS));
        assert!(resolved.contains(CAP_ATLAS));
        assert!(resolved.contains(CAP_AEGIS));
        assert!(resolved.contains(CAP_NEXUS));
    }

    // Strict headless forbids LUMEN II.
    if compiled.contains(CAP_LUMEN_II) {
        let err = CapabilityRegistry::validate_selection(
            CapabilityFlags(CAP_NEXUS | CAP_AEGIS | CAP_LUMEN_II),
            NEXUS_MODE_HEADLESS_STRICT,
        )
        .unwrap_err();
        assert_eq!(err, NexusError::InvalidCombination);
    }

    // Unknown capability bit rejected.
    assert!(matches!(
        CapabilityRegistry::validate_selection(CapabilityFlags(1 << 20), 0),
        Err(NexusError::CapabilityUnavailable(_))
    ));

    // Bad version / bad struct size / invalid serial+multiworker combo rejected.
    let mut s = NexusSettingsV1::minimal_headless(1);
    s.version = NEXUS_SETTINGS_VERSION + 1;
    assert_eq!(s.validate(), Err(NexusError::UnsupportedVersion));

    let mut s = NexusSettingsV1::minimal_headless(1);
    s.struct_size = 4;
    assert_eq!(s.validate(), Err(NexusError::InvalidStructSize));

    let mut s = NexusSettingsV1::minimal_headless(1);
    s.mode_flags |= NEXUS_MODE_SERIAL_ONLY;
    s.worker_count = 4;
    assert_eq!(s.validate(), Err(NexusError::InvalidCombination));
}

#[test]
fn nexus_single_owner_thread_affinity_lifecycle_and_repeated_reinit() {
    let make_valid_settings = |seed: u64| -> NexusSettingsV1 {
        let compiled = CapabilityRegistry::compiled_capabilities();
        if compiled.contains(CAP_ALL_AION) {
            NexusSettingsV1::full_simulation(seed)
        } else if compiled.contains(CAP_LUMEN_II) {
            NexusSettingsV1::renderer_only(seed)
        } else {
            NexusSettingsV1::minimal_headless(seed)
        }
    };
    let mut prev_hash = None;
    for cycle in 0..8u64 {
        let mut s = make_valid_settings(9999);
        s.mode_flags |= NEXUS_MODE_SERIAL_ONLY;
        s.worker_count = 1;
        let mut eng = NexusEngine::initialize(s).unwrap();
        assert_eq!(eng.lifecycle(), NexusLifecycleState::Initialized);
        assert_eq!(eng.allocated_workers(), 0, "serial config must allocate zero workers");
        let snap1 = eng.advance_tick(cycle ^ 0x1234).unwrap();
        let snap2 = eng.advance_tick(0x5678).unwrap();
        assert_eq!(snap1.tick, 1);
        assert_eq!(snap2.tick, 2);
        if cycle == 0 {
            prev_hash = Some(eng.advance_tick(0x9999).unwrap().state_hash);
        } else {
            assert_eq!(prev_hash, Some(eng.advance_tick(0x9999).unwrap().state_hash));
        }

        assert!(eng.pause().is_ok());
        assert!(matches!(eng.advance_tick(0), Err(NexusError::InvalidState { .. })));
        assert!(eng.resume().is_ok());
        assert!(eng.cancel_work().is_ok());
        assert!(eng.start().is_ok());
        assert!(eng.shutdown().is_ok());
        assert!(eng.shutdown().is_ok(), "shutdown must be idempotent");
        assert_eq!(eng.advance_tick(0), Err(NexusError::AlreadyShutDown));
        assert_eq!(eng.allocated_workers(), 0);
    }

    // Wrong-thread mutation must be rejected deterministically.
    let s = make_valid_settings(7);
    let mut eng = NexusEngine::initialize(s).unwrap();
    let res = thread::spawn(move || eng.advance_tick(1)).join().unwrap();
    assert_eq!(res, Err(NexusError::ThreadAffinityViolation));
}
