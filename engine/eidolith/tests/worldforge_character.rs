use eidolith::genesis::Size;
use eidolith::worldforge::terrain::{
    character::{Descent, Landform},
    TerrainProfile,
};
use eidolith::worldforge::WorldKey;

fn profile(seed: i64, slot: u8, size: Size) -> TerrainProfile {
    TerrainProfile::new(WorldKey {
        id: [slot; 16],
        seed,
        size,
    })
}

#[test]
fn terrain_character_survey_does_not_depend_on_slot_or_survey_order() {
    let a = profile(82, 3, Size::Tiny);
    let same_seed = profile(82, 9, Size::Tiny);
    let other_seed = profile(-17, 3, Size::Tiny);
    let mut distinct = 0;
    let mut seen = [false; 6];
    for (x, b) in (-512..512).zip((-512..512).rev()) {
        let forward = a.character(x).unwrap();
        let backward = same_seed.character(b).unwrap();
        assert_eq!(Some(forward), same_seed.character(x));
        assert_eq!(Some(backward), a.character(b));
        if Some(forward) != other_seed.character(x) {
            distinct += 1;
        }
        let slot = match forward.form {
            Landform::OceanShelf => 0,
            Landform::Shoreline => 1,
            Landform::Ridge => 2,
            Landform::Basin => 3,
            Landform::Slope => 4,
            Landform::Flatland => 5,
        };
        seen[slot] = true;
        assert!(forward.wet_ground_affinity <= 4096);
    }
    assert!(distinct > 850);
    assert!(seen.into_iter().filter(|v| *v).count() >= 5);
}

#[test]
fn coast_edges_and_negative_chunk_seams_keep_local_geometry() {
    let p = profile(19, 3, Size::Tiny);
    assert_eq!(p.character(-512).unwrap().form, Landform::OceanShelf);
    assert_eq!(p.character(511).unwrap().form, Landform::OceanShelf);
    assert_ne!(p.character(-512).unwrap().descent, Descent::West);
    assert_ne!(p.character(511).unwrap().descent, Descent::East);
    assert_eq!(p.character(-513), None);
    assert_eq!(p.character(512), None);
    assert_eq!(p.character(i32::MAX), None);
    for x in [-129, -128, -127, -33, -32, -31, -1, 0, 1, 31, 32, 33] {
        let result = p.character(x).unwrap();
        let y = p.column(x).unwrap().surface_y;
        let yl = p.column(x - 1).unwrap().surface_y;
        let yr = p.column(x + 1).unwrap().surface_y;
        match result.descent {
            Descent::West => assert!(yl > y.max(yr)),
            Descent::East => assert!(yr > y.max(yl)),
            Descent::Neither => assert!(yl == yr || y >= yl.max(yr)),
        }
        let prev = p.character(x - 1).unwrap();
        assert!(result.grade_q8.abs_diff(prev.grade_q8) <= 192);
    }
}
