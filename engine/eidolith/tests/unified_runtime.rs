use eidolith::aegis::{EnforcementState, SaveSealStatus};
use eidolith::kinetic::MoveIntent;
use eidolith::resonance::AudioFocusState;
use eidolith::runtime::{EidolithRuntime, EngineConfig, RuntimeFrameInput};
use eidolith::strata::WorldSizePreset;
use eidolith::velocity::ThermalState;

#[test]
fn unified_runtime_drives_all_subsystems_cohesively() {
    let cfg = EngineConfig {
        seed: 2026,
        world_preset: WorldSizePreset::Titanic,
        max_resident_chunks: 16,
        display_hz: 120,
        sim_tick_hz: 60,
        ..Default::default()
    };
    let mut rt = EidolithRuntime::new(cfg).expect("runtime init");
    assert!(rt.is_initialized());

    let mut ts_us = 0u64;
    let mut last_out = None;
    for frame in 0..120 {
        ts_us += 8_333; // 120 Hz frame cadence
        let out = rt.step_frame(RuntimeFrameInput {
            timestamp_us: ts_us,
            display_hz: 120,
            thermal_state: ThermalState::Nominal,
            move_intent: MoveIntent {
                move_x: 1.0,
                jump_pressed: frame == 10,
                jump_held: (10..25).contains(&frame),
                ..Default::default()
            },
            audio_focus: AudioFocusState::Gain,
            gpu_duration_us: None,
            fold_transition: frame == 60,
        });
        assert_eq!(out.enforcement, EnforcementState::Clear);
        assert!(out.resident_chunks <= 16);
        last_out = Some(out);
    }
    let out = last_out.unwrap();
    assert!(out.player_anchor.x > 0);

    // Real-time audio callback produces finite stereo PCM.
    let mut pcm = vec![0.0f32; 512];
    rt.render_audio(&mut pcm);
    assert!(pcm.iter().all(|s| s.is_finite() && s.abs() <= 1.0));

    // Sparse edit + HMAC-SHA256 sealed snapshot roundtrip.
    rt.world_mut().set_edit(10, -20, 3);
    let (snap, tag) = rt.export_sealed_world_snapshot();
    assert_eq!(rt.verify_world_snapshot(&snap, &tag), SaveSealStatus::Valid);
    let mut tampered = snap.clone();
    tampered[0] ^= 0xFF;
    assert_eq!(rt.verify_world_snapshot(&tampered, &tag), SaveSealStatus::QuarantinedMismatch);

    // SENTINEL reports real frame count and fold transition.
    let json = rt.export_sentinel_json();
    assert!(json.contains("\"total_frames\":120"));
    assert!(json.contains("\"fold_transitions\":1"));
    assert!(json.contains("\"gpu_mean_us\":\"unmeasured\""));

    rt.shutdown();
    assert!(!rt.is_initialized());
}
