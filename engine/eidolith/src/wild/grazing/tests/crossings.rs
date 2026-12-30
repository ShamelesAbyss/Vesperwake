use super::*;

const GAP: i32 = -57;
const FLOOR: i32 = -6;
const SPRIG: i32 = -59;
const DEER: i32 = 26;

// Tiny -29 has timber at spawn, a real treatment to the east and a
// banner deer home beyond it. Make a break in its route from normal stock.
fn cut() -> VesperWorld {
    let mut w = start(-29, UNIFIED);
    for verb in [120, 121, 122, 123, 124, 124, 124, 125] {
        for _ in 0..120 {
            if w.roots_frame(1)[3..7].contains(&verb) {
                break;
            }
            w.step_tick(0., false);
        }
        assert!(w.roots_use(1, w.roots_frame(1)[1] as u32, verb));
        if verb == 124 {
            for _ in 0..12 {
                w.step_tick(0., false);
            }
        }
    }
    assert!(w.sprig_at(SPRIG, FLOOR).is_some());
    assert!(w.mine(1, 1, GAP, FLOOR));
    assert!(!w.visitor_step(DEER, GAP, FLOOR - 1));
    w
}

fn plank(w: &mut VesperWorld, lay: bool) {
    let page = w.roots_frame(112);
    let index = (FLOOR - page[11]) * 25 + GAP - page[10];
    let op = if lay { 9 } else { 10 };
    assert!(w.roots_command(w.world_session_id, page[1] as u32, 278, (op << 10) | index));
    assert_eq!(w.roots.timber, page[9] + if lay { -1 } else { 1 });
    assert_eq!(w.has_platform(GAP, FLOOR), lay);
}

fn reopen(w: &VesperWorld) -> VesperWorld {
    let bytes = w.encode_save();
    let opened = VesperWorld::decode_save(&bytes, w.world_session_id + 1).unwrap();
    assert_eq!(opened.encode_save(), bytes);
    opened
}

// Read the real presentation rows, not a hand-constructed visitor.
fn deer(w: &VesperWorld) -> Option<(i32, i32, i32)> {
    for page in 1..5 {
        let rows = w.wildlife_page(page);
        for r in rows[1..].chunks_exact(9) {
            if (r[0], r[7], r[8]) == (DEER, -54, FLOOR) {
                return Some((r[1], r[2], r[4]));
            }
        }
    }
    None
}

#[test]
fn a_paid_crossing_changes_the_same_home_route_after_reopen() {
    let mut w = cut();
    let mut bank = reopen(&w);
    plank(&mut w, true);
    let mut span = reopen(&w);
    let mut crossed = false;
    for beat in 1..=100 {
        for _ in 0..3 {
            bank.step_tick(0., false);
            span.step_tick(0., false);
        }
        // Recruit the spawn zone first, then its eastern neighbour.
        if beat == 1 {
            assert_eq!(deer(&bank), deer(&span));
            continue;
        }
        assert!(deer(&bank).unwrap().0.div_euclid(16) > GAP);
        let (x, y, intent) = deer(&span).unwrap();
        if x.div_euclid(16) == GAP {
            assert_eq!((y, intent), (center(FLOOR - 1), 1));
            crossed = true;
        }
    }
    assert!(crossed);
    assert_eq!(deer(&span), Some((center(SPRIG), center(FLOOR - 1), FEED)));
    assert!(span.sprig_at(SPRIG, FLOOR).is_some());
    assert_eq!(span.roots.timber, w.roots.timber);
}

#[test]
fn an_existing_deer_can_use_a_newly_placed_board_immediately() {
    // Chopping may spook a resident towards a different sprig. Return
    // to a quiet bank, then complete the crossing while it is in view.
    let mut w = reopen(&cut());
    for _ in 0..12 {
        w.step_tick(0., false);
    }
    assert!(deer(&w).unwrap().0.div_euclid(16) > GAP);
    plank(&mut w, true);
    let mut crossed = false;
    for _ in 0..360 {
        w.step_tick(0., false);
        let (x, y, intent) = deer(&w).unwrap();
        if x.div_euclid(16) == GAP {
            assert_eq!(y, center(FLOOR - 1));
            crossed = true;
        }
        if intent == FEED && x.div_euclid(16) == SPRIG && crossed {
            return;
        }
    }
    panic!("No feeding across the new span, last pose {:?}", deer(&w));
}

#[test]
fn reclaim_underfoot_settles_the_same_deer_without_a_new_home() {
    let mut w = cut();
    plank(&mut w, true);
    let mut w = reopen(&w);
    for _ in 0..240 {
        w.step_tick(0., false);
        if deer(&w).is_some_and(|(x, _, _)| x.div_euclid(16) == GAP) {
            break;
        }
    }
    let (x, y, _) = deer(&w).unwrap();
    assert_eq!((x.div_euclid(16), y), (GAP, center(FLOOR - 1)));
    plank(&mut w, false);
    for _ in 0..9 {
        w.step_tick(0., false);
    }
    assert_eq!(deer(&w), Some((x, center(FLOOR), 3)));
    assert!(!reopen(&w).visitor_step(DEER, GAP, FLOOR - 1));
}

#[test]
fn a_walkway_is_not_habitat_and_needs_clearance() {
    let mut w = cut();
    plank(&mut w, true);
    assert!(w.visitor_step(DEER, GAP, FLOOR - 1));
    assert!(!w.visitor_cell(DEER, GAP, FLOOR - 1));
    assert!(!w.visitor_step(DEER + 1, GAP, FLOOR - 1));
    assert!(w.sprig_at(GAP, FLOOR).is_none());
    let soil = w.natural(GAP, FLOOR);
    assert_eq!(
        w.place(1, 2, GAP, FLOOR - 2, soil),
        crate::vesper_world::PLACE_READY
    );
    assert!(!w.visitor_step(DEER, GAP, FLOOR - 1));
}
