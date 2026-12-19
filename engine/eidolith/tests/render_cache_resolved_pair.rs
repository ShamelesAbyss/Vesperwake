use eidolith::{
    chunk::{Chunk, Viewport},
    frame::{FrameBuilder, FrameInput, Material, Viewport as FrameView},
    render_cache::{Cache, CacheError},
};

fn materials(chunk: Chunk, tiles: &[i32; 1024], ore: &[u8; 1024]) -> Vec<Material> {
    FrameBuilder::default()
        .prepare(FrameInput {
            viewport: FrameView {
                left: chunk.x * 32,
                top: chunk.y * 32,
                width: 32,
                height: 32,
            },
            tiles,
            ore,
        })
        .unwrap()
        .materials()
        .to_vec()
}

#[test]
fn resolved_reveal_retires_neighbor_and_stale_plan_preserves_third_chunk() {
    let left = Chunk { x: 0, y: 0 };
    let neighbor = Chunk { x: 1, y: 0 };
    let untouched = Chunk { x: 2, y: 0 };
    let view = Viewport {
        left: 0,
        top: 0,
        right: 64,
        bottom: 0,
    };
    let mut raw = [0; 1024];
    raw[31] = 4;
    let mut ore = [0; 1024];
    let hidden = materials(left, &raw, &ore);
    let mut ordinary_raw = [0; 1024];
    ordinary_raw[31] = 3;
    assert_eq!(hidden, materials(left, &ordinary_raw, &ore));
    ore[31] = 1;
    let revealed = materials(left, &raw, &ore);
    assert_eq!(
        (hidden[31], revealed[31]),
        (Material::Stone, Material::NaturalLumen)
    );
    let mut stone = [Material::Air; 1024];
    stone[0] = Material::Stone;
    let rest = [Material::Air; 1024];
    let mut cache = Cache::new(3, 7).unwrap();
    let initial = cache.plan(view, 0, 3, 0).unwrap();
    let payload = |keys: &[Chunk], is_revealed| {
        keys.iter()
            .map(|&key| {
                let cells = if key == left {
                    if is_revealed {
                        revealed.as_slice()
                    } else {
                        hidden.as_slice()
                    }
                } else if key == neighbor {
                    stone.as_slice()
                } else {
                    rest.as_slice()
                };
                (key, cells)
            })
            .collect::<Vec<_>>()
    };
    cache
        .apply_materials(&initial, 7, &payload(initial.loads(), false))
        .unwrap();
    let previous = [
        cache.get(left).unwrap(),
        cache.get(neighbor).unwrap(),
        cache.get(untouched).unwrap(),
    ];
    assert_eq!(previous[0].emissive, 0);
    let stale = cache.plan(view, 0, 3, 0).unwrap();
    // The caller supplies the affected neighbor, even when its local materials did not change.
    cache.invalidate_chunks(8, &[left, neighbor]).unwrap();
    assert_eq!(cache.get(left), None);
    assert_eq!(cache.get(neighbor), None);
    assert_eq!(cache.get(untouched), Some(previous[2]));
    assert_eq!(
        cache.apply_materials(&stale, 7, &[]),
        Err(CacheError::StaleAdmission)
    );
    assert_eq!(
        cache.apply_materials(&stale, 8, &[]),
        Err(CacheError::StaleAdmission)
    );
    let fresh = cache.plan(view, 0, 3, 0).unwrap();
    assert_eq!(fresh.loads().len(), 2);
    assert!(fresh.loads().contains(&left));
    assert!(fresh.loads().contains(&neighbor));
    cache
        .apply_materials(&fresh, 8, &payload(fresh.loads(), true))
        .unwrap();
    assert_eq!(cache.get(left).unwrap().emissive, 1);
    assert_ne!(
        cache.get(left).unwrap().material_fingerprint,
        previous[0].material_fingerprint
    );
    assert_eq!(cache.get(neighbor), Some(previous[1]));
    assert_eq!(cache.get(untouched), Some(previous[2]));
}
