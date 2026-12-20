//! GATE 1 — Single-authority edit rejection, event-ID replay dedup, stale world session
//! rejection, and rate-independent KINETIC deterministic stepping verification.
use eidolith::runtime::{EidolithRuntime, EngineConfig};
use eidolith::sentinel::WorkloadKind;
use eidolith::strata::WorldSizePreset;

#[test]
fn gate1_native_rejection_dedup_and_stale_session() {
    let mut rt = EidolithRuntime::new(EngineConfig {
        seed: 237019,
        world_preset: WorldSizePreset::Medium,
        max_resident_chunks: 16,
        workload: WorkloadKind::PlayableEngineValidation,
        ..Default::default()
    })
    .expect("runtime");

    let s1 = rt.begin_world_session(237019);
    assert!(s1 >= 1);

    // 1. Negative control: force native rejection on an otherwise VALID edit.
    rt.set_qa_force_reject_edits(true);
    let rej = rt.authorize_tile_edit(s1, 1, 1, 0, 0, 0.0, 0.0);
    assert!(rej.is_err(), "QA force-reject MUST refuse valid edit");
    assert_eq!(rt.tile_edits_applied(), 0);
    assert_eq!(rt.audio_events_sent(), 0);
    assert_eq!(rt.world().get_edit(1, 0), None);
    rt.set_qa_force_reject_edits(false);

    // 2. Accept once with event_id=10, then replay event_id=10 and older event_id=9.
    let rev = rt
        .authorize_tile_edit(s1, 10, 1, 0, 0, 0.0, 0.0)
        .expect("valid edit accepted");
    assert!(rev >= 1);
    assert_eq!(rt.tile_edits_applied(), 1);
    assert_eq!(rt.audio_events_sent(), 1);
    assert_eq!(rt.world().get_edit(1, 0), Some(0));

    assert!(rt.authorize_tile_edit(s1, 10, 1, 0, 0, 0.0, 0.0).is_err());
    assert!(rt.authorize_tile_edit(s1, 9, 1, 0, 5, 0.0, 0.0).is_err());
    assert_eq!(rt.tile_edits_applied(), 1, "replayed event_id must not mutate edit count");
    assert_eq!(rt.audio_events_sent(), 1, "replayed event_id must not emit duplicate audio");

    // 3. Switch world session -> stale action from s1 MUST be rejected cleanly.
    let s2 = rt.begin_world_session(999_999);
    assert!(s2 > s1);
    assert!(rt.authorize_tile_edit(s1, 11, 1, 0, 5, 0.0, 0.0).is_err());
    assert_eq!(rt.tile_edits_applied(), 1);
    assert!(rt.authorize_tile_edit(s2, 1, 1, 0, 5, 0.0, 0.0).is_ok());
    assert_eq!(rt.tile_edits_applied(), 2);
}

#[test]
fn gate1_authoritative_body_collision_and_rate_independence() {
    // World-space solid floor at world row ty >= 1 (recomputed per tick relative to floor(y)).
    let floor_mask_at = |_wx: f64, wy: f64| -> u32 {
        let base_y = wy.floor() as i64;
        let mut mask = 0u32;
        for dy in -2..=2i64 {
            if base_y + dy >= 1 {
                for dx in -2..=2i64 {
                    let bit = ((dy + 2) * 5 + (dx + 2)) as u32;
                    mask |= 1u32 << bit;
                }
            }
        }
        mask
    };

    let run_at_hz = |display_hz: u32| -> (f64, f64, f64, u64) {
        let mut rt = EidolithRuntime::new(EngineConfig {
            seed: 42,
            display_hz,
            sim_tick_hz: 60,
            ..Default::default()
        })
        .expect("runtime");
        let mut x = 0.5;
        let mut y = 0.28; // standing cleanly above ty=1 solid floor (0.28 + 0.72 == 1.0)
        let mut vy = 0.0;
        let mut jh = false;
        let mut ticks = 0u64;
        // Exact rational fixed-step accumulator: 1 second = 60 sim ticks at 60/90/120 Hz.
        let mut acc = 0u64;
        for _ in 0..display_hz {
            acc += 60;
            while acc >= u64::from(display_hz) {
                let jump = ticks == 5;
                let mask = floor_mask_at(x, y);
                let (nx, ny, nvy, njh, _ng) =
                    rt.step_authoritative_body(x, y, vy, jh, 0.5, jump, mask);
                x = nx;
                y = ny;
                vy = nvy;
                jh = njh;
                ticks += 1;
                acc -= u64::from(display_hz);
            }
        }
        (x, y, vy, ticks)
    };

    let r60 = run_at_hz(60);
    let r90 = run_at_hz(90);
    let r120 = run_at_hz(120);
    assert_eq!(r60.3, 60);
    assert_eq!(r90.3, 60);
    assert_eq!(r120.3, 60);
    assert!((r60.0 - r90.0).abs() < 1e-9 && (r60.0 - r120.0).abs() < 1e-9);
    assert!((r60.1 - r90.1).abs() < 1e-9 && (r60.1 - r120.1).abs() < 1e-9);
    assert!(r60.0 > 2.0, "expected rightward motion, got r60={r60:?}");
}
