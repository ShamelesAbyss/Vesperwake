use eidolith::{
    chunk::{plan_with_pins, Budget, Chunk, PlanError, Viewport},
    frame::{FrameBuilder, FrameInput, Viewport as FrameViewport},
    visibility::Visibility,
};

fn key(x: i32, y: i32) -> Chunk {
    Chunk { x, y }
}

fn view(x: i32) -> Viewport {
    Viewport {
        left: x,
        top: 0,
        right: x + 31,
        bottom: 31,
    }
}

fn budget(resident_limit: usize, max_loads: usize, max_evictions: usize) -> Budget {
    Budget {
        prefetch_rings: 0,
        resident_limit,
        max_loads,
        max_evictions,
    }
}

#[test]
fn pinned_residents_are_never_evicted_and_they_consume_capacity() {
    let residents = [key(0, 0), key(1, 0)];
    let pinned = [key(0, 0)];
    let planned = plan_with_pins(view(64), &residents, &pinned, budget(2, 1, 1)).unwrap();
    assert_eq!(planned.loads(), &[key(2, 0)]);
    assert_eq!(planned.evictions(), &[key(1, 0)]);

    let full = plan_with_pins(view(32), &pinned, &pinned, budget(1, 1, 1)).unwrap();
    assert!(full.loads().is_empty());
    assert!(full.evictions().is_empty());
}

#[test]
fn pin_and_resident_input_order_does_not_change_the_plan() {
    let residents_a = [key(0, 0), key(1, 0), key(-2, 0)];
    let residents_b = [key(-2, 0), key(0, 0), key(1, 0)];
    let pins_a = [key(0, 0), key(-2, 0)];
    let pins_b = [key(-2, 0), key(0, 0)];
    assert_eq!(
        plan_with_pins(view(64), &residents_a, &pins_a, budget(3, 2, 2)),
        plan_with_pins(view(64), &residents_b, &pins_b, budget(3, 2, 2))
    );
}

#[test]
fn rejects_duplicate_or_nonresident_pins() {
    let residents = [key(0, 0)];
    assert_eq!(
        plan_with_pins(
            view(0),
            &residents,
            &[key(0, 0), key(0, 0)],
            budget(1, 1, 1)
        ),
        Err(PlanError::InvalidPinned)
    );
    assert_eq!(
        plan_with_pins(view(0), &residents, &[key(1, 0)], budget(1, 1, 1)),
        Err(PlanError::InvalidPinned)
    );
    assert_eq!(
        plan_with_pins(view(0), &residents, &[key(i32::MIN, 0)], budget(1, 1, 1)),
        Err(PlanError::InvalidPinned)
    );
}

#[test]
fn visibility_admission_routes_pins_through_the_same_capacity_safe_plan() {
    let mut builder = FrameBuilder::default();
    let frame = builder
        .prepare(FrameInput {
            viewport: FrameViewport {
                left: 64,
                top: 0,
                width: 32,
                height: 32,
            },
            tiles: &[0; 1024],
            ore: &[0; 1024],
        })
        .unwrap();
    let visibility = Visibility::from_frame(frame).unwrap();
    let residents = [key(0, 0), key(1, 0)];
    let pinned = [key(0, 0)];
    let planned = visibility
        .admission_with_pins(&residents, &pinned, budget(2, 1, 1))
        .unwrap();
    assert_eq!(planned.loads(), &[key(2, 0)]);
    assert_eq!(planned.evictions(), &[key(1, 0)]);
}
