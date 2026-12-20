//! Deterministic surface-to-cave replay and single-authority parity verification
//! across KINETIC, STRATA, RESONANCE, AEGIS, and SENTINEL v4.
use eidolith::aegis::SaveSealStatus;
use eidolith::kinetic::MoveIntent;
use eidolith::resonance::AudioFocusState;
use eidolith::runtime::{EidolithRuntime, EngineConfig, RuntimeFrameInput};
use eidolith::sentinel::{LifecycleState, WorkloadKind};
use eidolith::strata::WorldSizePreset;
use eidolith::velocity::ThermalState;

fn run_replay(seed: u64) -> (i64, i64, u64, u64, Vec<u8>, [u8; 32], bool) {
    let cfg = EngineConfig {
        seed,
        world_preset: WorldSizePreset::Medium,
        max_resident_chunks: 16,
        display_hz: 120,
        sim_tick_hz: 60,
        workload: WorkloadKind::PlayableEngineValidation,
        ..Default::default()
    };
    let mut rt = EidolithRuntime::new(cfg).expect("init");
    let mut audio = rt.take_audio_stream().expect("audio");
    let mut pcm = [0.0f32; 256];
    let mut ts_us = 0u64;

    // 1. Walk right and jump on surface (60 Hz / 90 Hz / 120 Hz steady cadence).
    for frame in 0..90u64 {
        ts_us += 8_333;
        rt.set_lifecycle_state(LifecycleState::ActivePlay);
        let _ = rt.step_frame(RuntimeFrameInput {
            timestamp_us: ts_us,
            display_hz: 120,
            thermal_state: ThermalState::Nominal,
            move_intent: MoveIntent {
                move_x: 1.0,
                jump_pressed: frame == 20,
                jump_held: (20..34).contains(&frame),
                ..Default::default()
            },
            audio_focus: AudioFocusState::Gain,
            gpu_duration_us: None,
            fold_transition: frame == 45,
        });
        if frame % 4 == 0 {
            audio.render_interleaved_stereo(&mut pcm);
        }
    }

    let px = rt.player().anchor.x;
    let py = rt.player().anchor.y;

    // 2. Out-of-reach edit MUST fail cleanly without mutating edit or sound counts.
    let edits_before = rt.tile_edits_applied();
    let sounds_before = rt.audio_events_sent();
    assert!(rt.apply_tile_edit(px + 200, py, 0, px as f32, py as f32).is_err());
    assert_eq!(rt.tile_edits_applied(), edits_before);
    assert_eq!(rt.audio_events_sent(), sounds_before);

    // 3. Valid mining edit down into hillside + place lamp (material = 5) with monotonic event IDs.
    let rev1 = rt
        .apply_tile_edit_with_event_id(1, px, py + 1, 0, px as f32, py as f32)
        .expect("mine below");
    assert!(rev1 >= 1);
    // Replayed event_id MUST be rejected with zero duplicate edit or audio cue.
    let edits_mid = rt.tile_edits_applied();
    let sounds_mid = rt.audio_events_sent();
    assert!(rt
        .apply_tile_edit_with_event_id(1, px, py + 1, 0, px as f32, py as f32)
        .is_err());
    assert!(rt
        .apply_tile_edit_with_event_id(0, px, py + 1, 0, px as f32, py as f32)
        .is_err());
    assert_eq!(rt.tile_edits_applied(), edits_mid);
    assert_eq!(rt.audio_events_sent(), sounds_mid);
    let rev2 = rt
        .apply_tile_edit_with_event_id(2, px + 1, py + 1, 5, px as f32, py as f32)
        .expect("place lamp");
    assert!(rev2 > rev1);

    // 4. Pause/picker gap must NOT count as active_play_freezes; active stall MUST.
    ts_us += 250_000;
    rt.set_lifecycle_state(LifecycleState::DocumentPicker);
    let _ = rt.step_frame(RuntimeFrameInput {
        timestamp_us: ts_us,
        display_hz: 120,
        thermal_state: ThermalState::Nominal,
        move_intent: MoveIntent::default(),
        audio_focus: AudioFocusState::Duck,
        gpu_duration_us: None,
        fold_transition: false,
    });
    rt.set_lifecycle_state(LifecycleState::ActivePlay);

    let json = rt.export_sentinel_json();
    let picker_classified = json.contains("\"active_play_freezes\":0") && json.contains("\"long_recovery_gaps\":1");
    let (snap, tag) = rt.export_sealed_world_snapshot();
    assert_eq!(rt.verify_world_snapshot(&snap, &tag), SaveSealStatus::Valid);
    assert_eq!(rt.world().get_edit(px, py + 1), Some(0));
    assert_eq!(rt.world().get_edit(px + 1, py + 1), Some(5));

    let edits = rt.tile_edits_applied();
    let sounds = rt.audio_events_sent();
    rt.shutdown();
    (px, py, edits, sounds, snap, tag, picker_classified)
}

#[test]
fn deterministic_surface_to_cave_replay_matches_across_runs() {
    let a = run_replay(0x5EED_CAFE_1234);
    let b = run_replay(0x5EED_CAFE_1234);
    assert_eq!(a.0, b.0, "player anchor x diverged");
    assert_eq!(a.1, b.1, "player anchor y diverged");
    assert_eq!(a.2, b.2, "tile edit count diverged");
    assert_eq!(a.3, b.3, "sound event count diverged");
    assert_eq!(a.4, b.4, "EST1 sealed snapshot bytes diverged");
    assert_eq!(a.5, b.5, "AEGIS HMAC tag diverged");
    assert!(a.6, "document picker gap must classify into long_recovery_gaps, not active_play_freezes");
}

#[test]
fn production_main_activity_has_no_legacy_canvas_terrain_renderer() {
    let main_src = include_str!("../../../app/src/main/java/com/shamelessabyss/vesperwake/MainActivity.kt");
    let ui_atlas_src = include_str!("../../../app/src/main/java/com/shamelessabyss/vesperwake/LumenUiAtlas.kt");
    let demo_cpp_src = include_str!("../../eidolith-client-demo/main.cpp");
    assert!(
        !main_src.contains("terrainSprites?.draw("),
        "production MainActivity must not invoke legacy Canvas terrainSprites.draw()"
    );
    assert!(
        !main_src.contains("terrainSprites = TerrainSpritePainter("),
        "production MainActivity must not allocate legacy TerrainSpritePainter offscreen cache"
    );
    assert!(
        !main_src.contains("g.tick("),
        "production MainActivity must not run duplicate Kotlin Sandbox.tick()"
    );
    assert!(
        !main_src.contains("postInvalidateOnAnimation("),
        "production MainActivity must not drive Vulkan through View invalidation"
    );
    assert!(
        !main_src.contains("postInvalidateDelayed("),
        "production MainActivity must not drive Vulkan through delayed View invalidation"
    );
    assert!(
        !ui_atlas_src.contains("android.graphics."),
        "LumenUiAtlas must not depend on android.graphics.Canvas/Bitmap/Paint"
    );
    assert!(
        !demo_cpp_src.to_ascii_lowercase().contains("vesperwake"),
        "independent graphical client must not reference Vesperwake"
    );
    assert!(
        main_src.contains("hud.drawLumen("),
        "production MainActivity must render floating thumb controls through LUMEN"
    );
}

#[test]
fn independent_engine_has_zero_vesperwake_references() {
    let demo_src = include_str!("../examples/independent_engine_demo.rs");
    let runtime_src = include_str!("../src/runtime.rs");
    for forbidden in ["vesperwake", "Lanternfen", "Moonwake", "Surveyor", "Mosskipper"] {
        assert!(
            !demo_src.to_ascii_lowercase().contains(&forbidden.to_ascii_lowercase()),
            "independent demo references game-specific identifier: {forbidden}"
        );
        // runtime.rs mentions "Vesperwake" only in its doc comment stating zero game lore lives here.
        assert!(
            !runtime_src.contains("com.shamelessabyss"),
            "engine runtime must not reference game package"
        );
    }
}
