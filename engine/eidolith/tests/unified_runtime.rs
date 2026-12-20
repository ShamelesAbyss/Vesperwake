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

    // Split ownership: audio stream can be taken at most ONCE.
    let mut audio = rt.take_audio_stream().expect("first audio stream take");
    assert!(rt.take_audio_stream().is_none());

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

    // Real-time audio callback runs on its own exclusive stream handle.
    let mut pcm = vec![0.0f32; 512];
    audio.render_interleaved_stereo(&mut pcm);
    assert!(pcm.iter().all(|s| s.is_finite() && s.abs() <= 1.0));

    // Sparse edit + HMAC-SHA256 sealed snapshot roundtrip.
    rt.world_mut().set_edit(10, -20, 3);
    let (snap, tag) = rt.export_sealed_world_snapshot();
    assert_eq!(rt.verify_world_snapshot(&snap, &tag), SaveSealStatus::Valid);
    let mut tampered = snap.clone();
    tampered[0] ^= 0xFF;
    assert_eq!(
        rt.verify_world_snapshot(&tampered, &tag),
        SaveSealStatus::QuarantinedMismatch
    );

    // SENTINEL reports real frame count and fold transition.
    let json = rt.export_sentinel_json();
    assert!(json.contains("\"total_frames\":120"));
    assert!(json.contains("\"fold_transitions\":1"));
    assert!(json.contains("\"gpu_mean_us\":\"unmeasured\""));

    // Destroying runtime FIRST must safely silence the surviving audio stream via Arc<AudioChannel>.
    rt.shutdown();
    drop(rt);
    audio.render_interleaved_stereo(&mut pcm);
    assert!(audio.is_shut_down());
    assert!(pcm.iter().all(|&s| s == 0.0));
}
