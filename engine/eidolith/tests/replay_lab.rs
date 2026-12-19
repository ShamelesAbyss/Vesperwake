// SPDX-License-Identifier: Apache-2.0
#[path = "support/replay_lab.rs"]
mod replay_lab;

const FIXTURE: &str = include_str!("../fixtures/replay-lab-v1.txt");

#[test]
fn seeded_route_matches_independent_reference_and_rebuilds_edited_chunks() {
    let frames = replay_lab::build_snapshots(FIXTURE).unwrap();
    let names: Vec<_> = frames.iter().map(|frame| frame.name.as_str()).collect();
    assert!(names.contains(&"cold_entry"));
    assert!(names.contains(&"pan_west"));
    assert!(names.contains(&"pan_east"));
    assert!(names.contains(&"mined"));
    assert!(names.contains(&"placed"));
    assert!(names.contains(&"ore_hidden"));
    assert!(names.contains(&"ore_revealed"));
    assert!(names.contains(&"resize_unfolded"));
    assert!(names.contains(&"revisit_edited_chunks"));
    assert_eq!(frames.last().unwrap().viewport.width, 128);
    assert_eq!(frames.last().unwrap().viewport.height, 128);
    let report = replay_lab::execute_route(&frames, 8, 0).unwrap();
    assert_eq!(report.frames, frames.len());
}

#[test]
fn deliberately_skipped_invalidation_is_reported_and_recovery_passes() {
    replay_lab::stale_chunk_injection_detected().unwrap();
}
