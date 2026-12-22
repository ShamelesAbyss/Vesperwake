use eidolith::{
    chunk::Viewport,
    genesis::{Matter, Size},
    worldforge::{render_snapshot::SnapshotError, Profile, WorldKey, WorldSession},
};

fn make(seed: i64, profile: Profile) -> WorldSession {
    WorldSession::new_with_profile(
        WorldKey { id: [7; 16], seed, size: Size::Tiny },
        24,
        32,
        profile,
    ).unwrap()
}

#[test]
fn bounded_residency_failure_does_not_write() {
    let mut world = make(82, Profile::Continental);
    let view = Viewport { left: -1, right: 1, top: 155, bottom: 157 };
    let mut out = [0xA5; 42];
    assert_eq!(world.write_render_snapshot(view, &mut out), Err(SnapshotError::NotResident));
    assert_eq!(world.write_render_snapshot(view, &mut out[..35]), Err(SnapshotError::OutputTooShort));
    assert_eq!(world.write_render_snapshot(Viewport { left: i32::MIN, right: i32::MAX, ..view }, &mut out), Err(SnapshotError::Viewport));
    assert_eq!(out, [0xA5; 42]);
    world.advance(view, 24).unwrap();
    let snapshot = world.write_render_snapshot(view, &mut out).unwrap();
    assert_eq!(snapshot.bytes_written, 36);
    assert_eq!(snapshot.viewport, view);
    assert_eq!(snapshot.profile, Profile::Continental);
    assert_eq!(snapshot.world, world.key());
    assert_eq!(snapshot.format_version, 1);
    assert_eq!(out[36..], [0xA5; 6]);
}

#[test]
fn crop_and_adjacent_chunk_samples_match_and_seed_changes_output() {
    let view = Viewport { left: -36, right: 36, top: 135, bottom: 165 };
    let crop = Viewport { left: -1, right: 1, top: 143, bottom: 147 };
    let mut snapshots = Vec::new();
    for seed in [82, 82, -17] {
        let mut world = make(seed, Profile::Continental);
        assert_eq!(world.advance(view, 24), Some(true));
        let mut full = vec![0; 73 * 31 * 4];
        let mut slice = [0; 3 * 5 * 4];
        world.write_render_snapshot(view, &mut full).unwrap();
        world.write_render_snapshot(crop, &mut slice).unwrap();
        for row in 0..5 {
            let start = ((row + 8) * 73 + 35) * 4;
            assert_eq!(full[start..start + 12], slice[row * 12..row * 12 + 12]);
        }
        snapshots.push(full);
    }
    assert_eq!(snapshots[0], snapshots[1]);
    assert_ne!(snapshots[0], snapshots[2]);
}

#[test]
fn renderer_observes_authoritative_edits_without_affecting_save_bytes() {
    for profile in [Profile::Classic, Profile::Continental] {
        let mut world = make(82, profile);
        let y = world.surface(0).unwrap();
        let view = Viewport { left: 0, right: 0, top: y, bottom: y };
        world.advance(view, 24).unwrap();
        let mut before = [0; 4];
        let mut after = [0; 4];
        let save = world.snapshot();
        world.write_render_snapshot(view, &mut before).unwrap();
        assert_eq!(world.snapshot(), save);
        let (matter, material) = if before[0] == 9 { (Matter::Ice, 5) } else { (Matter::Obsidian, 9) };
        world.edit(0, y, matter).unwrap();
        world.write_render_snapshot(view, &mut after).unwrap();
        assert_eq!(after[0], material);
        assert_eq!(before[1..], after[1..]);
        let edited = world.snapshot();
        let mut reopened = WorldSession::reopen_with_profile(world.key(), 24, 32, profile, &edited).unwrap();
        reopened.advance(view, 24).unwrap();
        let mut after_reopen = [0; 4];
        reopened.write_render_snapshot(view, &mut after_reopen).unwrap();
        assert_eq!(after_reopen, after);
    }
}
