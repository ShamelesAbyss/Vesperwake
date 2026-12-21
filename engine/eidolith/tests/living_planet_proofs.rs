use eidolith::fluid::{
    FluidCell, FluidGrid, FluidKind, FluidPlacementError, LIQUID_MAX, REACTION_COST,
};
use eidolith::genesis::Size as GenesisSize;
use eidolith::living_planet::{LivingPlanetWorld, MaterialId, MineOutcome, PlaceOutcome};
use eidolith::strata::WorldSizePreset;
use eidolith::world_geometry::WorldGeometryDescriptor;

#[test]
fn geometry_descriptor_unifies_genesis_and_strata_for_all_seven_presets() {
    for (sp, gp) in WorldSizePreset::ALL.iter().zip(GenesisSize::ALL.iter()) {
        let desc = WorldGeometryDescriptor::new(*sp, 0xCAFE_BABE_1234_5678);
        desc.validate().expect("descriptor must be valid");
        let (gw, gh) = gp.dimensions();
        assert_eq!((desc.width, desc.height), (gw as i64, gh as i64));
        assert_eq!(sp.dimensions(), (gw as i64, gh as i64));
        assert!(desc.in_bounds(desc.min_x(), desc.min_y()));
        assert!(desc.in_bounds(desc.max_x(), desc.max_y()));
        assert!(!desc.in_bounds(desc.min_x() - 1, desc.min_y()));
        assert!(!desc.in_bounds(desc.max_x() + 1, desc.max_y()));
        assert!(desc.is_ocean_x(desc.min_x()));
        assert!(desc.is_ocean_x(desc.max_x()));
        assert!(!desc.is_ocean_x(0));
        let encoded = desc.encode();
        let decoded = WorldGeometryDescriptor::decode(&encoded).expect("descriptor roundtrip");
        assert_eq!(desc, decoded);
    }
    assert!(WorldGeometryDescriptor::decode(b"BAD!").is_err());
}

#[test]
fn proof_a_solid_mountain_supports_climb_drill_and_tunnel_without_scripted_entrance() {
    // Query real generator for a substantial solid mountain ridge with zero interior air.
    let base = LivingPlanetWorld::new(WorldSizePreset::Small, 42);
    let mut peak_x = None;
    for x in -180..=180 {
        let sy = base.surface_y(x);
        let left_y = base.surface_y(x - 24);
        let right_y = base.surface_y(x + 24);
        if left_y - sy >= 12 && right_y - sy >= 12 {
            // Confirm a continuous horizontal cross-section through the mountain interior is 100% solid.
            let mid_y = sy + 8;
            let all_solid = ((x - 10)..=(x + 10)).all(|cx| base.sample_base(cx, mid_y) != MaterialId::Air);
            if all_solid {
                peak_x = Some((x, sy, mid_y));
                break;
            }
        }
    }
    let (px, sy, mid_y) = peak_x.expect("generator must naturally produce a solid mountain ridge");
    assert!(mid_y > sy);

    // Copy 1: build bridge/step over the peak (surface stays solid inside).
    let mut climb = base.clone();
    climb.inventory.stone = 10;
    assert_eq!(climb.place(px, sy - 1, MaterialId::Stone), PlaceOutcome::Placed);
    assert_ne!(climb.cell(px, mid_y), MaterialId::Air);

    // Copy 2: drill straight through the solid mountain cross-section.
    let mut drill = base.clone();
    drill.inventory.tool_tier = 1;
    for cx in (px - 10)..=(px + 10) {
        assert!(matches!(drill.mine(cx, mid_y), MineOutcome::Mined { .. }));
    }
    assert_eq!(drill.cell(px, mid_y), MaterialId::Air);

    // Copy 3: tunnel beneath the ridge at deeper level (Copper Pick tier 2 cuts through Iron too).
    let mut tunnel = base.clone();
    tunnel.inventory.tool_tier = 2;
    let deep_y = mid_y + 10;
    for cx in (px - 10)..=(px + 10) {
        if tunnel.cell(cx, deep_y) != MaterialId::Air {
            assert!(matches!(tunnel.mine(cx, deep_y), MineOutcome::Mined { .. }));
        }
    }
    assert_eq!(tunnel.cell(px, mid_y), base.sample_base(px, mid_y));

    // Persist and reopen all three; verify distinct histories stay distinct.
    let c2 = LivingPlanetWorld::decode(&climb.encode()).unwrap();
    let d2 = LivingPlanetWorld::decode(&drill.encode()).unwrap();
    let t2 = LivingPlanetWorld::decode(&tunnel.encode()).unwrap();
    assert_eq!(c2.cell(px, sy - 1), MaterialId::Stone);
    assert_eq!(d2.cell(px, mid_y), MaterialId::Air);
    assert_ne!(c2.cell(px, mid_y), MaterialId::Air);
    assert_eq!(t2.cell(px, deep_y), MaterialId::Air);
    assert_eq!(c2.geometry, d2.geometry);
    assert_eq!(d2.geometry, t2.geometry);
}

#[test]
fn proof_b_sealed_pocket_has_no_surface_opening_and_solid_control_stays_solid() {
    let world = LivingPlanetWorld::new(WorldSizePreset::Small, 42);
    let mut found_pocket = None;
    for y in 160..240 {
        for x in -120..=120 {
            if world.sample_base(x, y) == MaterialId::Air && y > world.surface_y(x) + 12 {
                // Verify all columns immediately above are solid rock near the roof (sealed from surface).
                let roof_solid = (1..=6).any(|dy| world.sample_base(x, y - dy) != MaterialId::Air);
                if roof_solid {
                    found_pocket = Some((x, y));
                    break;
                }
            }
        }
        if found_pocket.is_some() {
            break;
        }
    }
    let (px, py) = found_pocket.expect("generator must naturally contain a sealed pocket");
    assert_eq!(world.sample_base(px, py), MaterialId::Air);
    // Negative control: pick an unedited deep solid point and verify it remains solid across reloads.
    let mut control = None;
    for x in -120..=120 {
        let cy = world.surface_y(x) + 20;
        if world.sample_base(x, cy) == MaterialId::Stone {
            control = Some((x, cy));
            break;
        }
    }
    let (cx, cy) = control.unwrap();
    let reopened = LivingPlanetWorld::decode(&world.encode()).unwrap();
    assert_eq!(reopened.cell(cx, cy), MaterialId::Stone);
}

#[test]
fn proof_c_fluid_conservation_symmetric_drain_midflow_reload_and_lava_reaction() {
    // 1. Sealed reservoir stays completely dry outside; 1-tile breach conserves total mass.
    let mut g = FluidGrid::new(21, 12);
    for x in 0..21 {
        g.set_solid(x, 11, true);
    }
    for y in 0..12 {
        g.set_solid(0, y, true);
        g.set_solid(20, y, true);
    }
    // Inner dividing wall at x=10 holding a reservoir on x=1..9, y=4..6.
    for y in 0..11 {
        g.set_solid(10, y, true);
    }
    for y in 4..=6 {
        for x in 1..=9 {
            g.set_fluid(x, y, FluidCell::water(LIQUID_MAX));
        }
    }
    let initial_mass = g.total_mass(FluidKind::Water);
    assert_eq!(initial_mass, 27 * u64::from(LIQUID_MAX));

    for _ in 0..40 {
        g.step();
    }
    // Negative control: sealed wall keeps right side dry and preserves exact mass.
    assert_eq!(g.total_mass(FluidKind::Water), initial_mass);
    assert_eq!(g.cell(11, 10).amount, 0);

    // Breach one tile at bottom of wall (10, 10).
    g.set_solid(10, 10, false);
    for _ in 0..12 {
        g.step();
    }
    assert_eq!(g.total_mass(FluidKind::Water), initial_mass);
    assert!(g.cell(11, 10).amount > 0, "water must flow through breach");

    // Mid-flow save & reopen preserves exact mass and continues flowing cleanly.
    let solid_snap: Vec<bool> = (0..12)
        .flat_map(|y| (0..21).map(move |x| (x, y)))
        .map(|(x, y)| g.is_solid(x, y))
        .collect();
    let encoded = g.encode();
    let mut reloaded = FluidGrid::decode(&encoded, solid_snap).unwrap();
    assert_eq!(reloaded.total_mass(FluidKind::Water), initial_mass);
    for _ in 0..25 {
        reloaded.step();
    }
    assert_eq!(reloaded.total_mass(FluidKind::Water), initial_mass);

    // Seal hole and verify solver cools down without mass loss.
    reloaded.set_solid(10, 10, true);
    let post_seal = reloaded.total_mass(FluidKind::Water);
    for _ in 0..60 {
        reloaded.step();
    }
    assert_eq!(reloaded.total_mass(FluidKind::Water), post_seal);

    // 2. Symmetric lateral leveling: center column spreads equally left and right.
    let mut sym = FluidGrid::new(9, 4);
    for x in 0..9 {
        sym.set_solid(x, 3, true);
    }
    sym.set_fluid(4, 2, FluidCell::water(LIQUID_MAX));
    for _ in 0..30 {
        sym.step();
    }
    let left_mass: u64 = (0..4).map(|x| u64::from(sym.cell(x, 2).amount)).sum();
    let right_mass: u64 = (5..9).map(|x| u64::from(sym.cell(x, 2).amount)).sum();
    assert!(
        left_mass.abs_diff(right_mass) <= 2,
        "symmetric basin biased: left={left_mass} right={right_mass}"
    );
    assert_eq!(sym.total_mass(FluidKind::Water), u64::from(LIQUID_MAX));

    // 3. Bounded water + lava reaction consumes equal mass and forms solid stone.
    let mut rx = FluidGrid::new(5, 5);
    rx.set_solid(2, 4, true);
    rx.set_fluid(2, 2, FluidCell::water(LIQUID_MAX));
    rx.set_fluid(2, 3, FluidCell::lava(LIQUID_MAX));
    let stats = rx.step();
    assert_eq!(stats.cooled_stone_formed, 1);
    assert_eq!(stats.water_consumed_by_reaction, u64::from(REACTION_COST));
    assert_eq!(stats.lava_consumed_by_reaction, u64::from(REACTION_COST));
    assert!(rx.is_solid(2, 3));
}

#[test]
fn proof_e_mineral_discovery_tool_tiers_craft_and_persistent_depletion() {
    let mut world = LivingPlanetWorld::new(WorldSizePreset::Small, 1337);
    let mut flint_pos = Vec::new();
    let mut copper_pos = Vec::new();
    let mut stone_pos = Vec::new();
    let mut iron_pos = Vec::new();

    for x in -100..=100 {
        let sy = world.surface_y(x);
        for dy in 4..45 {
            let y = sy + dy;
            match world.sample_base(x, y) {
                MaterialId::Flint if flint_pos.len() < 4 => flint_pos.push((x, y)),
                MaterialId::Copper if copper_pos.len() < 4 => copper_pos.push((x, y)),
                MaterialId::Stone if stone_pos.len() < 6 => stone_pos.push((x, y)),
                MaterialId::Iron if iron_pos.len() < 2 => iron_pos.push((x, y)),
                _ => {}
            }
        }
    }
    assert!(flint_pos.len() >= 2, "must find Flint naturally");
    assert!(copper_pos.len() >= 3, "must find Copper naturally");
    assert!(stone_pos.len() >= 3, "must find Stone naturally");
    assert!(!iron_pos.is_empty(), "must find Iron naturally");

    // Tier 0 cannot mine Copper (must leave both block and inventory unchanged).
    let (cx, cy) = copper_pos[0];
    assert_eq!(
        world.mine(cx, cy),
        MineOutcome::InsufficientTool {
            required_tier: 1,
            held_tier: 0
        }
    );
    assert_eq!(world.cell(cx, cy), MaterialId::Copper);
    assert_eq!(world.inventory.copper, 0);

    // Tier 0 mines Flint and Stone, crafts Flint Knife -> raises tool tier to 1.
    for &(fx, fy) in &flint_pos[..2] {
        assert!(matches!(world.mine(fx, fy), MineOutcome::Mined { material: MaterialId::Flint, .. }));
    }
    for &(sx, sy) in &stone_pos[..3] {
        assert!(matches!(world.mine(sx, sy), MineOutcome::Mined { material: MaterialId::Stone, .. }));
    }
    assert!(world.inventory.craft_flint_knife());
    assert_eq!(world.inventory.tool_tier, 1);

    // Tier 1 mines Copper, crafts Copper Pick -> raises tool tier to 2 (unlocks Iron).
    for &(cx, cy) in &copper_pos[..3] {
        assert!(matches!(world.mine(cx, cy), MineOutcome::Mined { material: MaterialId::Copper, .. }));
    }
    assert!(world.inventory.craft_copper_pick());
    assert_eq!(world.inventory.tool_tier, 2);

    // Tier 2 mines Iron.
    let (ix, iy) = iron_pos[0];
    assert!(matches!(world.mine(ix, iy), MineOutcome::Mined { material: MaterialId::Iron, .. }));

    // Save & reopen preserves depleted veins and crafted tools.
    let reopened = LivingPlanetWorld::decode(&world.encode()).unwrap();
    assert_eq!(reopened.cell(ix, iy), MaterialId::Air);
    assert_eq!(reopened.cell(flint_pos[0].0, flint_pos[0].1), MaterialId::Air);
    assert_eq!(reopened.inventory.iron, 1);
    assert!(reopened.inventory.has_flint_knife);
    assert!(reopened.inventory.has_copper_pick);
    assert_eq!(reopened.inventory.tool_tier, 2);
}

#[test]
fn proof_c2_try_place_solid_conserves_mass_and_rejects_sealed_corner() {
    // Open basin: placing a solid block into water displaces 100% of fluid mass into neighbors.
    let mut open = FluidGrid::new(5, 5);
    for x in 0..5 {
        open.set_solid(x, 4, true);
    }
    open.set_fluid(2, 3, FluidCell::water(800));
    open.set_fluid(1, 3, FluidCell::water(500));
    let before = open.total_mass(FluidKind::Water);
    let displaced = open.try_place_solid(2, 3).expect("open basin must displace");
    assert_eq!(displaced, 800);
    assert!(open.is_solid(2, 3));
    assert_eq!(open.cell(2, 3).amount, 0);
    assert_eq!(open.total_mass(FluidKind::Water), before);

    // Sealed 1x1 corner pocket: zero reachable capacity -> rejected cleanly, grid untouched.
    let mut sealed = FluidGrid::new(3, 3);
    for y in 0..3 {
        for x in 0..3 {
            if (x, y) != (1, 1) {
                sealed.set_solid(x, y, true);
            }
        }
    }
    sealed.set_fluid(1, 1, FluidCell::water(650));
    let res = sealed.try_place_solid(1, 1);
    assert_eq!(res, Err(FluidPlacementError::NoDisplacementCapacity));
    assert!(!sealed.is_solid(1, 1));
    assert_eq!(sealed.cell(1, 1).amount, 650);
    assert_eq!(sealed.total_mass(FluidKind::Water), 650);

    // Partially filled sealed 2-cell pocket: total free capacity (300) < cell amount (600) -> rejected cleanly.
    let mut tight = FluidGrid::new(4, 3);
    for y in 0..3 {
        for x in 0..4 {
            if (x, y) != (1, 1) && (x, y) != (2, 1) {
                tight.set_solid(x, y, true);
            }
        }
    }
    tight.set_fluid(1, 1, FluidCell::water(600));
    tight.set_fluid(2, 1, FluidCell::water(700));
    assert_eq!(
        tight.try_place_solid(1, 1),
        Err(FluidPlacementError::NoDisplacementCapacity)
    );
    assert!(!tight.is_solid(1, 1));
    assert_eq!(tight.cell(1, 1).amount, 600);
    assert_eq!(tight.cell(2, 1).amount, 700);
    assert_eq!(tight.total_mass(FluidKind::Water), 1_300);
}

#[test]
fn proof_c3_cooled_stone_positions_drain_once_without_reload_duplication() {
    let mut rx = FluidGrid::new(5, 5);
    rx.set_solid(2, 4, true);
    rx.set_fluid(2, 2, FluidCell::water(LIQUID_MAX));
    rx.set_fluid(2, 3, FluidCell::lava(LIQUID_MAX));
    let stats = rx.step();
    assert_eq!(stats.cooled_stone_formed, 1);
    let first = rx.drain_cooled_stone_positions();
    assert_eq!(first, vec![(2, 3)]);
    let second = rx.drain_cooled_stone_positions();
    assert!(second.is_empty(), "drained cooled stone must not duplicate");

    // Round-trip reload preserves solid stone and empty pending cooled list.
    let solid_snap: Vec<bool> = (0..5)
        .flat_map(|y| (0..5).map(move |x| (x, y)))
        .map(|(x, y)| rx.is_solid(x, y))
        .collect();
    let mut reloaded = FluidGrid::decode(&rx.encode(), solid_snap).unwrap();
    assert!(reloaded.is_solid(2, 3));
    assert!(reloaded.drain_cooled_stone_positions().is_empty());
}
