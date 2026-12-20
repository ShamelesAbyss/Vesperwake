//! Independent game-agnostic engine demonstration exercising EIDOLITH without Vesperwake rules.
use eidolith::kinetic::MoveIntent;
use eidolith::resonance::AudioFocusState;
use eidolith::runtime::{EidolithRuntime, EngineConfig, RuntimeFrameInput};
use eidolith::sentinel::WorkloadKind;
use eidolith::strata::WorldSizePreset;
use eidolith::velocity::ThermalState;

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
        if frame % 8 == 0 {
            audio.render_interleaved_stereo(&mut pcm);
        }
    }

    let (snap, tag) = rt.export_sealed_world_snapshot();
    println!("=== EIDOLITH INDEPENDENT ENGINE DEMO (HOST CPU ONLY) ===");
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
