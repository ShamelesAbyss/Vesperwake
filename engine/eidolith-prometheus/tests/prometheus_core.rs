use eidolith::resonance_acoustics::AcousticPath;
use eidolith::worldforge::overdrive::EcoPatch;
use eidolith_prometheus::anima::{
    evaluate_mycelith_pose, export_walk_contacts_json, solve_fabrik, solve_two_bone_ik,
    MycelithClip, MycelithSdf,
};
use eidolith_prometheus::argus::{
    measure_silhouette_quality, run_world_exploration_probe, verify_mycelith_walk_pin_drift,
};
use eidolith_prometheus::chroma::{synthesize_material_tiles, GrayScottField, MaterialId};
use eidolith_prometheus::flora::{generate_tree, FloraEnv, TreeSpecies};
use eidolith_prometheus::iconograph::{bake_ortho, BakeConfig, PaletteKind};
use eidolith_prometheus::math::{sha256_hex, Vec3};
use eidolith_prometheus::morphos::{extract_isosurface, sd_sphere, SdfHit, SdfScene};
use eidolith_prometheus::png::ImageRgba;
use eidolith_prometheus::sonora::{
    synthesize_modal_impact, synthesize_mycelith_voice, synthesize_sanctuary_soundscape,
    MycelithVoiceKind,
};

#[test]
fn sha256_matches_nist_vectors() {
    assert_eq!(
        sha256_hex(b""),
        "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    );
    assert_eq!(
        sha256_hex(b"abc"),
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    );
}

#[test]
fn png_encoder_emits_valid_signature_and_chunks() {
    let mut img = ImageRgba::new(16, 16, [24, 32, 48, 255]);
    img.fill_circle(8, 8, 5, [78, 206, 192, 255]);
    let bytes = img.encode_png();
    assert_eq!(&bytes[0..8], &[0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A]);
    assert_eq!(&bytes[12..16], b"IHDR");
    assert!(bytes.ends_with(b"IEND\xAE\x42\x60\x82"));
    // Byte-exact determinism check
    assert_eq!(bytes, img.encode_png());
}

#[test]
fn morphos_isosurface_extracts_closed_sphere_mesh() {
    struct UnitSphere;
    impl SdfScene for UnitSphere {
        fn eval(&self, p: Vec3) -> SdfHit {
            SdfHit {
                dist: sd_sphere(p, Vec3::ZERO, 1.0),
                mat_id: 2,
                uv: [0.0, 0.0],
                emissive: 0.0,
                tint: [1.0, 1.0, 1.0],
            }
        }
    }
    let mesh = extract_isosurface(&UnitSphere, Vec3::splat(-1.4), Vec3::splat(1.4), 12);
    assert!(mesh.vertices.len() > 80);
    assert!(mesh.indices.len() > 120);
    let obj = mesh.to_obj("unit_sphere");
    assert!(obj.contains("v "));
    assert!(obj.contains("vn "));
    assert!(obj.contains("f "));
}

#[test]
fn chroma_all_11_materials_and_gray_scott_are_deterministic_and_bounded() {
    let gs = GrayScottField::simulate(24, 24, 0.036, 0.062, 60, 42);
    assert!(gs.v.iter().all(|&x| x.is_finite() && (0.0..=1.0).contains(&x)));
    for mat in MaterialId::ALL {
        let a = synthesize_material_tiles(mat, 1001, 16);
        let b = synthesize_material_tiles(mat, 1001, 16);
        assert_eq!(a.samples.len(), 256);
        assert_eq!(a.samples[0].albedo, b.samples[0].albedo);
        let s = &a.samples[10];
        let nl = (s.normal[0] * s.normal[0] + s.normal[1] * s.normal[1] + s.normal[2] * s.normal[2]).sqrt();
        assert!((nl - 1.0).abs() < 1e-3);
    }
}

#[test]
fn flora_couples_to_eidolith_ecopatch() {
    let lush = EcoPatch {
        patch_id: 1,
        moisture: 900,
        light: 900,
        nutrients: 850,
        canopy: 600,
        biomass: 900,
        dormant: false,
        last_tick: 10,
    };
    let drought = EcoPatch {
        moisture: 80,
        dormant: true,
        biomass: 200,
        ..lush
    };
    let t_lush = generate_tree(
        TreeSpecies::CanopyOak,
        777,
        FloraEnv::from_eco_patch(&lush, 0.8, Vec3::ZERO, Vec3::Y),
    );
    let t_drought = generate_tree(
        TreeSpecies::CanopyOak,
        777,
        FloraEnv::from_eco_patch(&drought, 0.8, Vec3::ZERO, Vec3::Y),
    );
    assert!(!t_lush.branches.is_empty());
    assert!(!t_lush.clusters.is_empty());
    assert_ne!(t_lush.clusters[0].color, t_drought.clusters[0].color);
}

#[test]
fn anima_ik_and_mycelith_walk_contact_pin_drift_near_zero() {
    let root = Vec3::new(0.0, 0.5, 0.0);
    let target = Vec3::new(0.1, 0.05, 0.0);
    let (mid, end) = solve_two_bone_ik(root, target, Vec3::new(0.5, 0.25, 0.0), 0.3, 0.3);
    assert!(((mid - root).length() - 0.3).abs() < 0.01);
    assert!(((end - mid).length() - 0.3).abs() < 0.01);

    let mut chain = [Vec3::ZERO, Vec3::new(0.0, 0.5, 0.0), Vec3::new(0.0, 1.0, 0.0)];
    solve_fabrik(&mut chain, Vec3::new(0.6, 0.6, 0.0), 12);
    assert!((chain[2] - Vec3::new(0.6, 0.6, 0.0)).length() < 0.05);

    let (drift, pass) = verify_mycelith_walk_pin_drift(42.0, 1.5);
    assert!(pass, "walk contact drift too high: {drift}");
    assert!(drift < 0.01, "expected exact world-locked stance, got {drift}");

    let json = export_walk_contacts_json(42.0);
    assert!(json.contains("\"samples\""));
    assert!(json.contains("\"walk_l_cycle0\""));
    assert!(json.contains("\"walk_r_cycle0\""));
}

#[test]
fn iconograph_bakes_clean_silhouette_with_zero_orphans() {
    let pose = evaluate_mycelith_pose(MycelithClip::Idle, 0);
    let sdf = MycelithSdf { pose, recenter_x: true, yaw_rad: 0.45 };
    let cfg = BakeConfig {
        width: 48,
        height: 48,
        supersample: 1,
        eye: Vec3::new(0.0, 0.9, 4.2),
        target: Vec3::new(0.0, 0.68, 0.0),
        world_width: 1.65,
        world_height: 1.65,
        palette: PaletteKind::Sanctuary,
        ..BakeConfig::default()
    };
    let out = bake_ortho(&sdf, &cfg);
    let rep = measure_silhouette_quality(&out.sprite);
    assert!(rep.pass, "silhouette QA failed: {rep:?}");
    assert_eq!(rep.orphan_pixels, 0);
}

#[test]
fn sonora_audio_stays_within_headroom_and_is_distinct() {
    let path = AcousticPath {
        distance: 4.0,
        occlusion_gain: 0.9,
        enclosure: 0.6,
        brightness: 0.85,
        pan: 0.0,
        occluded_tiles: 0,
    };
    let wood = synthesize_modal_impact(MaterialId::Wood, 1.0, path, 250, 99);
    let crystal = synthesize_modal_impact(MaterialId::Crystal, 1.0, path, 250, 99);
    assert!(wood.iter().all(|&s| s.is_finite() && s.abs() <= 1.0));
    assert!(crystal.iter().all(|&s| s.is_finite() && s.abs() <= 1.0));
    assert_ne!(wood[120], crystal[120]);

    let chirp = synthesize_mycelith_voice(MycelithVoiceKind::CuriousChirp, 0.0, 42);
    assert!(chirp.iter().all(|&s| s.is_finite() && s.abs() <= 1.0));

    let scape = synthesize_sanctuary_soundscape(600, 123);
    assert!(scape.iter().all(|&s| s.is_finite() && s.abs() <= 1.0));
}

#[test]
fn argus_world_probe_passes_on_real_eidolith_worldplan() {
    let rep = run_world_exploration_probe(20261230);
    assert!(rep.pass, "world probe failed: {rep:?}");
    assert!(rep.lighting_parity_exact);
    assert!(rep.ecology_reload_idempotent);
    assert!(rep.ai_reacted_to_noise);
}

#[test]
fn aion_hereditas_bridge_and_single_biome_placement_are_deterministic() {
    use eidolith_prometheus::argus::verify_single_biome_placement;
    use eidolith_prometheus::morphos::MorphosGenome;

    let g = MorphosGenome::from_aion_hereditas_values("mycelith", 20261230, &[0, 500, 1000], 1000);
    assert_eq!(g.genes.len(), 3);
    assert!((g.genes[0] - 0.0).abs() < 1e-6);
    assert!((g.genes[1] - 0.5).abs() < 1e-6);
    assert!((g.genes[2] - 1.0).abs() < 1e-6);

    let p1 = verify_single_biome_placement(20261230);
    let p2 = verify_single_biome_placement(20261230);
    assert_eq!(p1, p2);
    assert!(p1.pass, "single biome placement failed: {p1:?}");
    assert!(p1.distinct_positions);
}
