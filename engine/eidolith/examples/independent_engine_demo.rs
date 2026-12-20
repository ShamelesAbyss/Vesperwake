//! Independent game-agnostic engine demonstration exercising EIDOLITH without any game-specific
//! assets, lore, save schema, or game rules.
//!
//! Demonstrates:
//! - Moving sprite position driven by `KINETIC` fixed-step physics + input intent
//! - Camera tracking coordinate derived from player world anchor
//! - Generic UI text label formatted from runtime state
//! - One spatial sound cue triggered through `RESONANCE`
//! - `STRATA` chunk streaming + `AEGIS` sealed snapshot roundtrip + `SENTINEL` v4 telemetry
use eidolith::kinetic::MoveIntent;
use eidolith::resonance::{AudioFocusState, SoundId};
use eidolith::runtime::{EidolithRuntime, EngineConfig, RuntimeFrameInput};
use eidolith::sentinel::WorkloadKind;
use eidolith::strata::WorldSizePreset;
use eidolith::velocity::ThermalState;

struct DemoSprite {
    x: f32,
    y: f32,
    label: String,
}

struct DemoCamera {
    center_x: f32,
    center_y: f32,
}

fn main() {
    let config = EngineConfig {
        seed: 0xE1D0_1174,
        world_preset: WorldSizePreset::Titanic,
        max_resident_chunks: 32,
        display_hz: 120,
        sim_tick_hz: 60,
        workload: WorkloadKind::HostCpuBenchmark,
        ..Default::default()
    };
    let mut rt = EidolithRuntime::new(config).expect("init failed");
    let mut audio = rt.take_audio_stream().expect("audio stream");
    let mut pcm = [0.0f32; 512];
    let mut ts_us = 0u64;

    let mut sprite = DemoSprite {
        x: rt.player().anchor.x as f32,
        y: rt.player().anchor.y as f32,
        label: String::from("NeutralClientSprite"),
    };
    let mut camera = DemoCamera {
        center_x: sprite.x,
        center_y: sprite.y,
    };

    // Trigger one generic neutral sound cue.
    let sound_ok = rt.play_gameplay_sound(SoundId::Landing, 5, 0.7, 0.0, 0.0);

    for frame in 0..1000u64 {
        ts_us += 8_333;
        let _ = rt.step_frame(RuntimeFrameInput {
            timestamp_us: ts_us,
            display_hz: 120,
            thermal_state: ThermalState::Nominal,
            move_intent: MoveIntent {
                move_x: 1.0,
                jump_pressed: frame % 90 == 0,
                jump_held: (frame % 90) < 15,
                ..Default::default()
            },
            audio_focus: AudioFocusState::Gain,
            gpu_duration_us: None,
            fold_transition: frame == 500,
        });
        sprite.x = rt.player().anchor.x as f32 + rt.player().local_x;
        sprite.y = rt.player().anchor.y as f32 + rt.player().local_y;
        camera.center_x = sprite.x;
        camera.center_y = sprite.y;
        sprite.label = format!("Sprite@({:.1},{:.1})", sprite.x, sprite.y);
        if frame % 8 == 0 {
            audio.render_interleaved_stereo(&mut pcm);
        }
    }

    let (snap, tag) = rt.export_sealed_world_snapshot();
    println!("=== EIDOLITH INDEPENDENT ENGINE DEMO (HOST CPU ONLY) ===");
    println!(
        "sprite_label={} camera=({:.1},{:.1}) sound_queued={}",
        sprite.label, camera.center_x, camera.center_y, sound_ok
    );
    println!(
        "world_preset={} logical_tiles={} resident_chunks={}/32 player_anchor=({}, {})",
        rt.world().preset().as_str(),
        rt.world().preset().logical_tile_count(),
        rt.world().resident_chunk_count(),
        rt.player().anchor.x,
        rt.player().anchor.y
    );
    println!(
        "sealed_snapshot_bytes={} verify={:?}",
        snap.len(),
        rt.verify_world_snapshot(&snap, &tag)
    );
    println!("SENTINEL_JSON={}", rt.export_sentinel_json());
    rt.shutdown();
}
