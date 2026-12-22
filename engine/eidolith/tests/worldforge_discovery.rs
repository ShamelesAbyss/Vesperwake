use std::collections::{BTreeSet, VecDeque};

use eidolith::genesis::{Matter, Size};
use eidolith::worldforge::discovery::{
    body_fits, collect_exposed_resources, evaluate_opportunity, fauna_opportunity,
    find_shortest_route, has_line_of_sight, is_fauna_supported, is_valid_stance,
    run_blind_walk, verify_witness, ContinentalWorldView, DiscoveryOutcome, GridWorld,
    Opportunity, OpportunityKey, OpportunityKind, ReferencePolicy, RouteWitness, SearchBudget,
    SnapshotStamp, StepAction, TileWorld, TraversalProfile, WalkStrategy,
};
use eidolith::worldforge::population::{query_with_profile, Region, REGION_SIDE};
use eidolith::worldforge::{Profile, WorldKey};

fn test_stamp(id_byte: u8, rev: u64) -> SnapshotStamp {
    SnapshotStamp {
        world: WorldKey {
            id: [id_byte; 16],
            seed: 42,
            size: Size::Tiny,
        },
        profile: Profile::Continental,
        revision: rev,
    }
}

fn flat_grid(width: i32, height: i32, floor_y: i32) -> GridWorld {
    let mut g = GridWorld::filled(test_stamp(1, 1), 0, 0, width, height, Matter::Air);
    for x in 0..width {
        for y in floor_y..height {
            g.set(x, y, Matter::Stone);
        }
    }
    g
}

#[test]
fn rejects_blocked_footprint_and_tiny_headroom() {
    let mut g = flat_grid(16, 12, 8);
    // Create a 1-tile-high tunnel under stone ceiling at y=6
    g.set(6, 6, Matter::Stone);
    g.set(7, 6, Matter::Stone);
    let profile = TraversalProfile::new_traveler();
    assert!(is_valid_stance(5, 7, &profile, |x, y| g.matter(x, y)));
    assert!(!body_fits(6, 7, &profile, |x, y| g.matter(x, y)));
    assert!(!is_valid_stance(6, 7, &profile, |x, y| g.matter(x, y)));

    // Floating air cell has no footing.
    assert!(!is_valid_stance(5, 4, &profile, |x, y| g.matter(x, y)));

    // Grounded fauna supported check rejects missing headroom.
    let key = WorldKey { id: [7; 16], seed: 82, size: Size::Tiny };
    let pop = query_with_profile(key, Profile::Continental, Region { x: 0, y: 5 }).unwrap();
    let cand = pop.fauna.into_iter().flatten().find(|c| c.movement == eidolith::worldforge::population::Movement::Grounded);
    if let Some(c) = cand {
        let mut gg = GridWorld::filled(test_stamp(7, 1), c.x - 4, c.y - 4, 9, 9, Matter::Air);
        gg.set(c.x, c.y + 1, Matter::Soil);
        assert!(is_fauna_supported(&gg, c));
        gg.set(c.x, c.y - 1, Matter::Stone); // block headroom
        assert!(!is_fauna_supported(&gg, c));
    }
}

#[test]
fn strictly_rejects_diagonal_corner_cutting() {
    let mut g = flat_grid(12, 12, 8);
    // Build diagonally pinching stone blocks between (4,7) and (5,6):
    // block at (4,6) and (5,7) so moving (4,7) -> (5,6) cuts a solid diagonal seam.
    g.set(4, 6, Matter::Stone);
    g.set(5, 7, Matter::Stone);
    g.set(5, 6, Matter::Air);
    let profile = TraversalProfile::new_traveler();
    let witness = RouteWitness {
        expected_stamp: g.stamp(),
        start: (4, 7),
        goal: (5, 6),
        steps: vec![StepAction::Walk { to: (5, 6) }],
        total_cost: 10,
        excavations: 0,
        placements: 0,
        hazards_crossed: 0,
    };
    assert_eq!(
        verify_witness(&g, &profile, |_, _| false, &witness, g.stamp()),
        Err(DiscoveryOutcome::UnreachableWithinModel)
    );
    let jump_witness = RouteWitness {
        steps: vec![StepAction::Jump { to: (5, 6) }],
        ..witness
    };
    assert_eq!(
        verify_witness(&g, &profile, |_, _| false, &jump_witness, g.stamp()),
        Err(DiscoveryOutcome::UnreachableWithinModel)
    );
}

#[test]
fn detects_unreachable_ledge_and_bridge_unlocks_it() {
    // 5-tile gap over solid bedrock floor (too wide for new_traveler jump_reach=3)
    // and ledge 4 tiles high (too high for jump_height=3).
    let mut g = flat_grid(24, 16, 12);
    for x in 14..24 {
        for y in 7..12 {
            g.set(x, y, Matter::Stone);
        }
    }
    let new_p = TraversalProfile::new_traveler();
    let prep_p = TraversalProfile::prepared_traveler();
    let budget = SearchBudget {
        max_expansions: 6_000,
        max_radius_x: 24,
        max_radius_y: 16,
        max_cost: 2_000,
    };
    let (out_new, _, _) = find_shortest_route(&g, &new_p, |_, _| false, (10, 11), (16, 6), 0, budget);
    assert_eq!(out_new, DiscoveryOutcome::UnreachableWithinModel);

    // Prepared traveler places a stepping block against the cliff wall and climbs!
    let (out_prep, route_prep, _) =
        find_shortest_route(&g, &prep_p, |_, _| false, (10, 11), (16, 6), 1, budget);
    assert_eq!(out_prep, DiscoveryOutcome::Reached);
    let w = route_prep.expect("witness must exist");
    assert!(w.placements > 0, "expected bridge/step placement to unlock high ledge");
    assert!(verify_witness(&g, &prep_p, |_, _| false, &w, g.stamp()).is_ok());
}

#[test]
fn detects_one_way_pit_trap() {
    // Start at top (4,3), drop 6 tiles (safe_fall=6) into a walled pit at (5,9) -> cannot jump out!
    let mut g = flat_grid(14, 14, 10);
    for y in 4..10 {
        for x in 0..5 {
            g.set(x, y, Matter::Stone);
        }
        for x in 7..14 {
            g.set(x, y, Matter::Stone);
        }
    }
    let profile = TraversalProfile::new_traveler();
    let opp = Opportunity {
        id: OpportunityKey::ConnectedDeposit {
            origin_x: 5,
            origin_y: 9,
            kind: OpportunityKind::UsableResource,
        },
        kind: OpportunityKind::UsableResource,
        anchor: (5, 9),
        region: Region { x: 0, y: 0 },
        required_tool_tier: 0,
        label: "pit_drop_prize",
        detail_count: 1,
    };
    let assess = evaluate_opportunity(
        &g,
        &profile,
        |_, _| false,
        &ReferencePolicy,
        (4, 3),
        opp,
        true,
        SearchBudget {
            max_expansions: 2_000,
            max_radius_x: 16,
            max_radius_y: 16,
            max_cost: 800,
        },
    );
    assert!(assess.reachable);
    assert_eq!(assess.can_exit, Some(false));
    assert!(assess.is_one_way_trap);
}

#[test]
fn tool_tier_gate_and_protected_mining_are_enforced() {
    let mut g = flat_grid(16, 12, 8);
    // Solid stone wall from x=7..=7 sealing right side.
    for y in 0..8 {
        g.set(7, y, Matter::Stone);
    }
    // Tier 1 cannot mine Stone.
    let basic = TraversalProfile::basic_excavator();
    let opp_stone = Opportunity {
        id: OpportunityKey::ConnectedDeposit {
            origin_x: 10,
            origin_y: 7,
            kind: OpportunityKind::UsableResource,
        },
        kind: OpportunityKind::UsableResource,
        anchor: (10, 7),
        region: Region { x: 0, y: 0 },
        required_tool_tier: 2,
        label: "stone_seam",
        detail_count: 1,
    };
    let a1 = evaluate_opportunity(
        &g,
        &basic,
        |_, _| false,
        &ReferencePolicy,
        (4, 7),
        opp_stone.clone(),
        true,
        SearchBudget::default(),
    );
    assert_eq!(
        a1.outcome,
        DiscoveryOutcome::MissingPrerequisite { required_tool_tier: 2 }
    );

    // Witness trying to mine a protected tile must be rejected.
    let prep = TraversalProfile::prepared_traveler();
    let bad = RouteWitness {
        expected_stamp: g.stamp(),
        start: (6, 7),
        goal: (6, 7),
        steps: vec![StepAction::Excavate { target: (7, 7) }],
        total_cost: 40,
        excavations: 1,
        placements: 0,
        hazards_crossed: 0,
    };
    assert_eq!(
        verify_witness(&g, &prep, |x, _| x == 7, &bad, g.stamp()),
        Err(DiscoveryOutcome::UnreachableWithinModel)
    );

    // Unprotected prepared traveler mines through the wall and reaches goal.
    let (out, route, _) = find_shortest_route(
        &g,
        &prep,
        |_, _| false,
        (5, 7),
        (10, 7),
        1,
        SearchBudget {
            max_expansions: 5_000,
            max_radius_x: 16,
            max_radius_y: 12,
            max_cost: 1_500,
        },
    );
    assert_eq!(out, DiscoveryOutcome::Reached);
    assert!(route.unwrap().excavations >= 2);
}

#[test]
fn stale_snapshot_and_budget_exhausted_never_report_false_unreachable() {
    let g = flat_grid(40, 12, 8);
    let profile = TraversalProfile::new_traveler();
    let (out, w, _) = find_shortest_route(
        &g,
        &profile,
        |_, _| false,
        (2, 7),
        (35, 7),
        0,
        SearchBudget {
            max_expansions: 10, // exhausted long before reaching x=35
            max_radius_x: 40,
            max_radius_y: 12,
            max_cost: 2_000,
        },
    );
    assert_eq!(out, DiscoveryOutcome::BudgetExhausted);
    assert!(w.is_none());

    let valid = RouteWitness {
        expected_stamp: test_stamp(1, 1),
        start: (2, 7),
        goal: (3, 7),
        steps: vec![StepAction::Walk { to: (3, 7) }],
        total_cost: 10,
        excavations: 0,
        placements: 0,
        hazards_crossed: 0,
    };
    assert_eq!(
        verify_witness(&g, &profile, |_, _| false, &valid, test_stamp(1, 2)),
        Err(DiscoveryOutcome::StaleSnapshot)
    );
    assert_eq!(
        verify_witness(&g, &profile, |_, _| false, &valid, test_stamp(2, 1)),
        Err(DiscoveryOutcome::StaleSnapshot)
    );
}

#[test]
fn hidden_ore_is_concealed_and_line_of_sight_stops_at_rock() {
    let mut g = flat_grid(20, 12, 5);
    assert!(has_line_of_sight(&g, (2, 4), (10, 4)));
    assert!(!has_line_of_sight(&g, (2, 4), (10, 8)));

    // Put a stone wall blocking sight to a hidden opportunity.
    for y in 0..5 {
        g.set(6, y, Matter::Stone);
    }
    assert!(!has_line_of_sight(&g, (2, 4), (10, 4)));

    let hidden_opp = Opportunity {
        id: OpportunityKey::ConnectedDeposit {
            origin_x: 10,
            origin_y: 4,
            kind: OpportunityKind::UsableResource,
        },
        kind: OpportunityKind::UsableResource,
        anchor: (10, 4),
        region: Region { x: 0, y: 0 },
        required_tool_tier: 0,
        label: "behind_wall",
        detail_count: 1,
    };
    let walk = run_blind_walk(
        &g,
        &TraversalProfile::new_traveler(),
        &[hidden_opp],
        (2, 4),
        WalkStrategy::CueFollowing,
        30,
        15,
    );
    assert!(walk.visible_clues_seen.is_empty());
    assert!(walk.first_action_cost.is_none());

    // Connected exposed resource dedup check on Continental world:
    let key = WorldKey { id: [9; 16], seed: 82, size: Size::Tiny };
    let view = ContinentalWorldView::new(key, 1);
    let seams = collect_exposed_resources(&view, -64, 64, 150, 260, key);
    let unique: BTreeSet<_> = seams.iter().map(|o| o.id).collect();
    assert_eq!(unique.len(), seams.len(), "each connected deposit must deduplicate to one ID");
}

#[test]
fn brute_force_bfs_crosschecks_new_traveler_reachability() {
    // Small jagged terrain: compare A* oracle against exhaustive BFS over legal Walk/Jump/Drop steps.
    let mut g = flat_grid(18, 12, 9);
    g.set(5, 8, Matter::Stone);
    g.set(6, 7, Matter::Stone);
    g.set(6, 8, Matter::Stone);
    g.set(7, 6, Matter::Stone);
    g.set(7, 7, Matter::Stone);
    g.set(7, 8, Matter::Stone);
    // Gap at x=9..=10
    for x in 9..=10 {
        for y in 9..12 {
            g.set(x, y, Matter::Air);
        }
    }
    let profile = TraversalProfile::new_traveler();
    let start = (1, 8);
    let mut bfs_seen = BTreeSet::new();
    let mut q = VecDeque::new();
    bfs_seen.insert(start);
    q.push_back(start);
    while let Some(p) = q.pop_front() {
        for dx in -profile.jump_reach..=profile.jump_reach {
            for dy in -profile.jump_height..=profile.safe_fall {
                let to = (p.0 + dx, p.1 + dy);
                if bfs_seen.contains(&to) {
                    continue;
                }
                let ok_walk = RouteWitness {
                    expected_stamp: g.stamp(),
                    start: p,
                    goal: to,
                    steps: vec![StepAction::Walk { to }],
                    total_cost: 0,
                    excavations: 0,
                    placements: 0,
                    hazards_crossed: 0,
                };
                let ok_jump = RouteWitness {
                    steps: vec![StepAction::Jump { to }],
                    ..ok_walk.clone()
                };
                let ok_drop = RouteWitness {
                    steps: vec![StepAction::Drop { to }],
                    ..ok_walk
                };
                if verify_witness(&g, &profile, |_, _| false, &ok_walk, g.stamp()).is_ok()
                    || verify_witness(&g, &profile, |_, _| false, &ok_jump, g.stamp()).is_ok()
                    || verify_witness(&g, &profile, |_, _| false, &ok_drop, g.stamp()).is_ok()
                {
                    bfs_seen.insert(to);
                    q.push_back(to);
                }
            }
        }
    }

    for &goal in &[(7, 5), (12, 8), (16, 8)] {
        let (out, w, _) = find_shortest_route(
            &g,
            &profile,
            |_, _| false,
            start,
            goal,
            0,
            SearchBudget {
                max_expansions: 2_000,
                max_radius_x: 18,
                max_radius_y: 12,
                max_cost: 1_000,
            },
        );
        let bfs_reachable = bfs_seen.contains(&goal);
        assert_eq!(
            out == DiscoveryOutcome::Reached,
            bfs_reachable,
            "A* and brute-force BFS disagreed on goal {goal:?}"
        );
        if let Some(witness) = w {
            assert!(verify_witness(&g, &profile, |_, _| false, &witness, g.stamp()).is_ok());
        }
    }
}

#[test]
fn order_independence_and_same_seed_isolation() {
    let key_a = WorldKey { id: [1; 16], seed: 82, size: Size::Tiny };
    let key_b = WorldKey { id: [2; 16], seed: 82, size: Size::Tiny };
    let regions = [Region { x: -2, y: 2 }, Region { x: -1, y: 2 }, Region { x: 0, y: 2 }, Region { x: 1, y: 2 }];

    let fwd: Vec<_> = regions
        .iter()
        .map(|&r| query_with_profile(key_a, Profile::Continental, r).unwrap())
        .collect();
    let rev: Vec<_> = regions
        .iter()
        .rev()
        .map(|&r| query_with_profile(key_a, Profile::Continental, r).unwrap())
        .rev()
        .collect();
    assert_eq!(fwd, rev);

    let pop_b = query_with_profile(key_b, Profile::Continental, Region { x: 0, y: 2 }).unwrap();
    for (fa, fb) in fwd[2].fauna.iter().zip(pop_b.fauna.iter()) {
        if let (Some(a), Some(b)) = (fa, fb) {
            assert_ne!(a.id, b.id, "distinct world IDs with same seed must never share CandidateId");
            assert_eq!(fauna_opportunity(*a).anchor, fauna_opportunity(*b).anchor);
        }
    }
    // Check cross-region seam coordinates are addressable by ContinentalWorldView.
    let view = ContinentalWorldView::new(key_a, 1);
    assert!(view.contains(REGION_SIDE, 0));

    // V2Reachable policy must also be west-vs-east order-independent and keep V1 untouched.
    use eidolith::worldforge::population::{query_with_policy, PlacementPolicy, POPULATION_VERSION_V2};
    let v1_direct = query_with_profile(key_a, Profile::Continental, Region { x: 0, y: 2 }).unwrap();
    let v1_policy = query_with_policy(key_a, Profile::Continental, Region { x: 0, y: 2 }, PlacementPolicy::V1Legacy).unwrap();
    assert_eq!(v1_direct, v1_policy, "V1Legacy must be 100% bit-identical to query_with_profile");
    let fwd_v2: Vec<_> = regions
        .iter()
        .map(|&r| query_with_policy(key_a, Profile::Continental, r, PlacementPolicy::V2Reachable).unwrap())
        .collect();
    let rev_v2: Vec<_> = regions
        .iter()
        .rev()
        .map(|&r| query_with_policy(key_a, Profile::Continental, r, PlacementPolicy::V2Reachable).unwrap())
        .rev()
        .collect();
    assert_eq!(fwd_v2, rev_v2, "V2Reachable must be west-vs-east order-independent");
    for r in &fwd_v2 {
        for c in r.fauna.iter().flatten() {
            assert_eq!(c.id.population_version, POPULATION_VERSION_V2);
        }
        if let Some(lm) = r.landmark {
            assert_eq!(lm.id.population_version, POPULATION_VERSION_V2);
        }
    }
}

#[test]
fn empty_region_and_multi_region_continental_walk() {
    let key = WorldKey { id: [5; 16], seed: -17, size: Size::Tiny };
    let view = ContinentalWorldView::new(key, 1);
    let profile = TraversalProfile::new_traveler();
    let spawn = eidolith::worldforge::discovery::resolve_spawn(&view, 0, &profile).expect("spawn");
    let mut opps = Vec::new();
    for rx in -2..=2 {
        for ry in 0..8 {
            if let Some(pop) = query_with_profile(key, Profile::Continental, Region { x: rx, y: ry }) {
                for c in pop.fauna.into_iter().flatten() {
                    if is_fauna_supported(&view, c) {
                        opps.push(fauna_opportunity(c));
                    }
                }
            }
        }
    }
    let walk = run_blind_walk(&view, &profile, &opps, spawn, WalkStrategy::RightFirst, 80, 12);
    assert!(walk.steps_taken > 0);
    assert!(!walk.trail.is_empty());
    // Empty opportunity list yields NoCandidate cleanly.
    let empty_walk = run_blind_walk(&view, &profile, &[], spawn, WalkStrategy::LeftFirst, 10, 12);
    assert_eq!(empty_walk.outcome, DiscoveryOutcome::NoCandidate);
}
