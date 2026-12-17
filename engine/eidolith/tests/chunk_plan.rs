use eidolith::chunk::{plan, Budget, Chunk, PlanError, Viewport, MAX_RESIDENT};

fn key(x: i32, y: i32) -> Chunk {
    Chunk { x, y }
}

fn pixel(x: i32, y: i32) -> Viewport {
    Viewport {
        left: x,
        top: y,
        right: x,
        bottom: y,
    }
}

fn budget(cap: usize) -> Budget {
    Budget {
        prefetch_rings: 1,
        resident_limit: cap,
        max_loads: cap,
        max_evictions: cap,
    }
}

#[test]
fn crosses_negative_and_positive_chunk_edges_and_never_wraps() {
    for (world, chunk) in [(-33, -2), (-32, -1), (-1, -1), (0, 0), (31, 0), (32, 1)] {
        assert_eq!(
            plan(pixel(world, world), &[], budget(1)).unwrap().loads(),
            &[key(chunk, chunk)]
        );
    }
    for edge in [i32::MIN, i32::MAX] {
        let p = plan(pixel(edge, edge), &[], budget(9)).unwrap();
        assert_eq!(p.loads()[0], Chunk::from_world(edge, edge));
        assert_eq!(p.loads().len(), 4);
    }
}

#[test]
fn replay_is_deterministic_with_visibility_ring_and_row_major_ties() {
    let view = Viewport {
        left: -1,
        top: 0,
        right: 0,
        bottom: 0,
    };
    let empty = plan(view, &[], budget(8)).unwrap();
    assert_eq!(
        &empty.loads()[..6],
        &[
            key(-1, 0),
            key(0, 0),
            key(-1, -1),
            key(0, -1),
            key(-2, 0),
            key(1, 0)
        ]
    );
    let a = [key(-9, 9), key(9, 9), key(-1, 0)];
    let b = [a[1], a[2], a[0]];
    assert_eq!(plan(view, &a, budget(3)), plan(view, &b, budget(3)));
}

#[test]
fn fills_vacancy_then_evicts_only_lowest_priority_to_fit_budget() {
    let mut b = budget(5);
    b.max_evictions = 2;
    b.max_loads = 4;
    let resident = [key(0, 0), key(8, 7), key(-7, -7), key(8, 8)];
    let planned = plan(pixel(0, 0), &resident, b).unwrap();
    assert_eq!(planned.loads(), &[key(0, -1), key(-1, 0), key(1, 0)]);
    assert_eq!(planned.evictions(), &[key(8, 8), key(8, 7)]);

    let mut state: Vec<_> = resident
        .into_iter()
        .filter(|k| !planned.evictions().contains(k))
        .collect();
    state.extend(planned.loads());
    assert_eq!(state.len(), b.resident_limit);
    b.max_evictions = 0;
    let no_eviction = plan(pixel(0, 0), &state, b).unwrap();
    assert!(no_eviction.loads().is_empty());
    assert!(no_eviction.evictions().is_empty());
    b.max_evictions = 2;
    let last = plan(pixel(0, 0), &state, b).unwrap();
    assert_eq!(last.loads(), &[key(0, 1)]);
    assert_eq!(last.evictions(), &[key(-7, -7)]);
}

#[test]
fn rejects_excessive_or_invalid_work_and_accepts_exact_candidate_limit() {
    let limit = Viewport {
        left: 0,
        top: 0,
        right: 511,
        bottom: 511,
    };
    let b = Budget {
        prefetch_rings: 0,
        ..budget(MAX_RESIDENT)
    };
    let p = plan(limit, &[], b).unwrap();
    assert_eq!(p.loads().len(), MAX_RESIDENT);
    assert_eq!(
        plan(
            Viewport {
                right: 512,
                ..limit
            },
            &[],
            b
        ),
        Err(PlanError::CandidateLimit)
    );
    assert_eq!(
        plan(Viewport { left: 600, ..limit }, &[], b),
        Err(PlanError::InvalidViewport)
    );
    assert_eq!(
        plan(pixel(0, 0), &[key(0, 0), key(0, 0)], b),
        Err(PlanError::InvalidResidency)
    );
    assert_eq!(
        plan(pixel(0, 0), &[key(i32::MIN, 0)], b),
        Err(PlanError::InvalidResidency)
    );
    assert_eq!(
        plan(
            pixel(0, 0),
            &[],
            Budget {
                prefetch_rings: 5,
                ..b
            }
        ),
        Err(PlanError::InvalidBudget)
    );
}
