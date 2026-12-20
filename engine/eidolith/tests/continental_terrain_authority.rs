
use eidolith::genesis::{Matter, Size};
use eidolith::vesper_world::{VesperWorld, TILE_AIR, TILE_BEDROCK, TILE_EARTH, TILE_MOSS};
use eidolith::worldforge::{terrain::TerrainProfile, WorldKey};

fn key(id: u8, seed: i64, size: Size) -> WorldKey {
    WorldKey { id: [id; 16], seed, size }
}

#[test]
fn continental_collision_mining_and_view_share_the_native_edit_authority() {
    let k = key(17, 82, Size::Tiny);
    let mut w = VesperWorld::begin_continental(k, 43).unwrap();
    let untouched = VesperWorld::begin_continental(key(18, k.seed, k.size), 44).unwrap();
    let x = w.x.floor() as i32;
    let ground = w.surface(x);
    let t = w.tile(x, ground);
    let mut view = [255; 3];
    assert!(matches!(t, TILE_MOSS | TILE_EARTH | eidolith::vesper_world::TILE_STONE));
    assert!(!w.blocked(w.x, w.y));
    assert!(w.blocked(w.x, f64::from(ground)));
    assert_eq!(w.sample_viewport(x, ground - 1, 1, 3, &mut view), 3);
    assert_eq!(view[1], t);
    assert!(w.mine(43, 1, x, ground));
    assert_eq!(w.inventory[usize::from(t)], 1);
    assert_eq!(w.natural(x, ground), t);
    assert_eq!(w.tile(x, ground), TILE_AIR);
    assert_eq!(untouched.tile(x, ground), t);
    assert_eq!(w.sample_viewport(x, ground - 1, 1, 3, &mut view), 3);
    assert_eq!(view[1], TILE_AIR);
    w.step_tick(0.0, false);
    assert!(!w.blocked(w.x, w.y));
    assert_eq!(w.edit_count(), 1);
}

#[test]
fn continental_uses_engine_extents_and_exposes_original_matter_separately() {
    for size in [Size::Tiny, Size::Titanic] {
        let k = key(1, -17, size);
        let w = VesperWorld::begin_continental(k, 1).unwrap();
        let terrain = TerrainProfile::new(k);
        let offset = terrain.column(0).unwrap().surface_y - 8;
        let (width, height) = size.dimensions();
        let sea = terrain.column(0).unwrap().sea_y - offset;
        let x = -width / 2;
        assert_eq!(w.continental_key(), Some(k));
        assert_eq!(w.surface(x), terrain.column(x).unwrap().surface_y - offset);
        assert_eq!(w.continental_cell(x, sea).unwrap().matter, Matter::Water);
        assert_eq!(w.tile(x, sea), TILE_AIR);
        assert_eq!(w.tile(width / 2, sea), TILE_BEDROCK);
        assert_eq!(w.tile(x, height - offset - 1), TILE_BEDROCK);
        assert_eq!(w.tile(x, i32::MIN), TILE_BEDROCK);
        assert_eq!(w.tile(x, i32::MAX), TILE_BEDROCK);
        let lava_y = height * 15 / 16 + 2 - offset;
        let lava_x = (-200..200)
            .find(|&x| w.continental_cell(x, lava_y).is_some_and(|c| c.matter == Matter::Lava))
            .unwrap();
        assert_eq!(w.tile(lava_x, lava_y), TILE_BEDROCK);
    }
}

#[test]
fn continental_worlds_spawn_with_free_body_and_starter_terrain() {
    for size in Size::ALL {
        for seed in [-99, 0, 1, 82, 1000001] {
            let w = VesperWorld::begin_continental(key(9, seed, size), 1).unwrap();
            assert!(!w.blocked(w.x, w.y), "seed {seed}, size {size:?}");
            let x = w.x.floor() as i32;
            let ground = w.surface(x);
            assert!(matches!(w.tile(x, ground), TILE_MOSS | TILE_EARTH | eidolith::vesper_world::TILE_STONE));
        }
    }
    assert!(VesperWorld::new_continental(key(0, 101, Size::Tiny), 1).is_none());
}

#[test]
fn classic_generator_remains_default_and_reopens_legacy_bytes() {
    let w = VesperWorld::begin(82, 77);
    let baseline = w.encode_save();
    assert_eq!(u32::from_be_bytes(baseline[4..8].try_into().unwrap()), 3);
    let classic = VesperWorld::decode_save(&baseline, 23).unwrap();
    assert_eq!(classic.continental_key(), None);
    assert_eq!(classic.encode_save(), baseline);
    assert!((-200..200).all(|x| classic.surface(x) == w.surface(x)));
}

#[test]
fn continental_never_exposes_the_authored_classic_road_even_at_seed_eight() {
    let mut w = VesperWorld::begin_continental(
        WorldKey { id: [14; 16], seed: 8, size: Size::Medium }, 1,
    ).unwrap();
    assert_eq!(w.road_frame(), [0; 28]);
    assert!(!w.road_use(1, 0, 1, 0));
}
