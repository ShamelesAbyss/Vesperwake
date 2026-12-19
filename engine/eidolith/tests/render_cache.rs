use eidolith::{
    chunk::{Chunk, Viewport},
    frame::Material,
    render_cache::{Cache, CacheError, RenderChunk},
};

fn view(x: i32) -> Viewport {
    Viewport {
        left: x,
        top: 0,
        right: x,
        bottom: 0,
    }
}

fn payload(key: Chunk) -> RenderChunk {
    RenderChunk {
        key,
        material_fingerprint: 11,
        drawable: 10,
        emissive: 2,
    }
}

#[test]
fn rejection_is_atomic_before_and_after_existing_residency() {
    let mut c = Cache::new(1, 2).unwrap();
    let a = c.plan(view(-1), 0, 1, 1).unwrap();
    assert_eq!(a.generation(), 2);
    let k = a.loads()[0];
    assert_eq!(c.apply(&a, 2, &[]), Err(CacheError::InvalidPayload));
    c.apply(&a, 2, &[payload(k)]).unwrap();
    let b = c.plan(view(0), 0, 1, 1).unwrap();
    assert_eq!(b.evictions(), &[k]);
    let incoming = payload(b.loads()[0]);
    assert_eq!(
        c.apply(
            &b,
            2,
            &[RenderChunk {
                emissive: 11,
                ..incoming
            }]
        ),
        Err(CacheError::InvalidPayload)
    );
    assert_eq!(
        c.apply(&b, 2, &[payload(k)]),
        Err(CacheError::InvalidPayload)
    );
    assert_eq!(c.get(k), Some(payload(k)));
    assert_eq!(c.get(incoming.key), None);
    c.apply(&b, 2, &[incoming]).unwrap();
    assert_eq!(c.get(k), None);
    assert_eq!(c.get(incoming.key), Some(incoming));
    assert_eq!(
        c.apply(&a, 2, &[payload(k)]),
        Err(CacheError::StaleAdmission)
    );
}

#[test]
fn invalidation_rejects_out_of_order_generations_and_stale_payloads() {
    let mut c = Cache::new(1, 8).unwrap();
    let old = c.plan(view(0), 0, 1, 1).unwrap();
    let incoming = payload(old.loads()[0]);
    c.apply(&old, 8, &[incoming]).unwrap();
    assert_eq!(c.invalidate(8), Err(CacheError::InvalidGeneration));
    assert_eq!(c.get(incoming.key), Some(incoming));
    c.invalidate(10).unwrap();
    assert_eq!(c.get(incoming.key), None);
    assert_eq!(
        c.apply(&old, 8, &[incoming]),
        Err(CacheError::StaleAdmission)
    );
    let new = c.plan(view(0), 0, 1, 1).unwrap();
    assert_eq!(
        c.apply(&new, 8, &[incoming]),
        Err(CacheError::StaleAdmission)
    );
    c.apply(&new, 10, &[incoming]).unwrap();
}

#[test]
fn planner_budget_and_capacity_cannot_be_bypassed() {
    assert!(matches!(Cache::new(0, 0), Err(CacheError::InvalidCapacity)));
    let mut c = Cache::new(1, 0).unwrap();
    let d = Cache::new(2, 0).unwrap();
    let external = d.plan(view(0), 0, 1, 0).unwrap();
    assert_eq!(
        c.apply(&external, 0, &[payload(external.loads()[0])]),
        Err(CacheError::StaleAdmission)
    );
    let a = c.plan(view(0), 0, 1, 0).unwrap();
    c.apply(&a, 0, &[payload(a.loads()[0])]).unwrap();
    let idle = c.plan(view(32), 0, 1, 0).unwrap();
    assert!(idle.loads().is_empty());
    assert!(idle.evictions().is_empty());
    c.apply(&idle, 0, &[]).unwrap();
}

#[test]
fn material_admission_builds_stable_complete_chunk_summaries_atomically() {
    let mut cache = Cache::new(1, 7).unwrap();
    let admission = cache.plan(view(0), 0, 1, 0).unwrap();
    let key = admission.loads()[0];
    let mut materials = vec![Material::Air; 32 * 32];
    materials[0] = Material::Moss;
    materials[1] = Material::NaturalLumen;
    materials[2] = Material::InstalledLumen;
    materials[3] = Material::Stone;

    let partial = [(key, &materials[..materials.len() - 1])];
    assert_eq!(
        cache.apply_materials(&admission, 7, &partial),
        Err(CacheError::InvalidPayload)
    );
    assert_eq!(cache.get(key), None);

    let wrong_key = [(Chunk { x: 1, y: 0 }, materials.as_slice())];
    assert_eq!(
        cache.apply_materials(&admission, 7, &wrong_key),
        Err(CacheError::InvalidPayload)
    );
    assert_eq!(cache.get(key), None);

    let full = [(key, materials.as_slice())];
    assert_eq!(
        cache.apply_materials(&admission, 8, &full),
        Err(CacheError::StaleAdmission)
    );
    assert_eq!(cache.get(key), None);
    cache.apply_materials(&admission, 7, &full).unwrap();
    assert_eq!(
        cache.get(key),
        Some(RenderChunk {
            key,
            material_fingerprint: 0xa9f1fa87fafcd0dc,
            drawable: 4,
            emissive: 2,
        })
    );
    assert_eq!(
        cache.apply_materials(&admission, 7, &full),
        Err(CacheError::StaleAdmission)
    );
}
