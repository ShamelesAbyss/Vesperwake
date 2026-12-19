use eidolith::{
    chunk::{Chunk, Viewport, MAX_RESIDENT},
    render_cache::{Cache, CacheError, RenderChunk},
};

fn key(x: i32, y: i32) -> Chunk {
    Chunk { x, y }
}

fn four_chunk_view() -> Viewport {
    Viewport {
        left: 0,
        top: 0,
        right: 32,
        bottom: 32,
    }
}

fn payload(key: Chunk, fingerprint: u64) -> RenderChunk {
    RenderChunk {
        key,
        material_fingerprint: fingerprint,
        drawable: 20,
        emissive: 2,
    }
}

#[test]
fn invalidation_reloads_only_changed_residents_and_rejects_old_admissions() {
    let mut cache = Cache::new(4, 11).unwrap();
    let initial = cache.plan(four_chunk_view(), 0, 4, 0).unwrap();
    assert_eq!(initial.loads().len(), 4);
    let initial_payloads: Vec<_> = initial
        .loads()
        .iter()
        .copied()
        .map(|key| payload(key, (key.x as u32 as u64) << 32 | key.y as u32 as u64))
        .collect();
    cache.apply(&initial, 11, &initial_payloads).unwrap();

    let resident = [key(0, 0), key(1, 0), key(0, 1), key(1, 1)];
    let before: Vec<_> = resident.map(|key| cache.get(key).unwrap()).to_vec();
    let stale_admission = cache.plan(four_chunk_view(), 0, 4, 0).unwrap();
    assert!(stale_admission.loads().is_empty());

    cache.invalidate_chunks(12, &[key(0, 0)]).unwrap();
    assert_eq!(cache.get(key(0, 0)), None);
    for (index, unchanged) in resident[1..].iter().enumerate() {
        assert_eq!(cache.get(*unchanged), Some(before[index + 1]));
    }
    assert_eq!(
        cache.apply(&stale_admission, 11, &[]),
        Err(CacheError::StaleAdmission)
    );

    let reload = cache.plan(four_chunk_view(), 0, 4, 0).unwrap();
    assert_eq!(reload.loads(), &[key(0, 0)]);
    cache.apply(&reload, 12, &[payload(key(0, 0), 99)]).unwrap();
    assert_eq!(cache.get(key(0, 0)), Some(payload(key(0, 0), 99)));
    for (index, unchanged) in resident[1..].iter().enumerate() {
        assert_eq!(cache.get(*unchanged), Some(before[index + 1]));
    }
}

#[test]
fn malformed_invalidation_sets_leave_generation_and_residency_unchanged() {
    let mut cache = Cache::new(1, 23).unwrap();
    let initial = cache.plan(four_chunk_view(), 0, 1, 0).unwrap();
    let resident = initial.loads()[0];
    let original = payload(resident, 45);
    cache.apply(&initial, 23, &[original]).unwrap();

    assert_eq!(
        cache.invalidate_chunks(23, &[resident]),
        Err(CacheError::InvalidGeneration)
    );
    assert_eq!(
        cache.invalidate_chunks(24, &[resident, resident]),
        Err(CacheError::InvalidInvalidationSet)
    );
    assert_eq!(
        cache.invalidate_chunks(24, &[key(i32::MIN, 0)]),
        Err(CacheError::InvalidInvalidationSet)
    );

    let too_many: [Chunk; MAX_RESIDENT + 1] = std::array::from_fn(|index| key(index as i32, 0));
    assert_eq!(
        cache.invalidate_chunks(24, &too_many),
        Err(CacheError::InvalidInvalidationSet)
    );
    assert_eq!(cache.get(resident), Some(original));
    let still_current = cache.plan(four_chunk_view(), 0, 1, 0).unwrap();
    assert_eq!(still_current.generation(), 23);
    assert!(still_current.loads().is_empty());
}
