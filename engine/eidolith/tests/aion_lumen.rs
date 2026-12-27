use eidolith::lumen_aion::{
    AionLight, AnimationBlender, EnvWeights, LumenAionPipeline, LumenQuadInstance,
    RegionalEnvironmentKernel, SpriteSubmission,
};

#[test]
fn lumen_aion_blending_animation_residency_culling_occlusion_and_resource_loss() {
    assert_eq!(std::mem::size_of::<LumenQuadInstance>(), 68);

    // 1. Isolated anomalous sample must NOT flip skyline weights.
    let mut samples = vec![EnvWeights { coastal: 0.9, highland: 0.1, arid: 0.0, cavern: 0.0, thermal: 0.0 }; 256];
    samples[127] = EnvWeights { coastal: 0.0, highland: 0.0, arid: 0.0, cavern: 0.0, thermal: 1.0 }; // 1-tile spike
    let avg = RegionalEnvironmentKernel::sample_weighted_window(&samples);
    assert!(avg.thermal < 0.005, "1-tile spike must shift thermal weight by <0.5%, got {}", avg.thermal);
    assert!(avg.coastal > 0.89);

    // 2. Interrupted blend & direction reversal stay smooth (zero snap discontinuity).
    let mut kernel = RegionalEnvironmentKernel::new(
        EnvWeights { coastal: 1.0, highland: 0.0, arid: 0.0, cavern: 0.0, thermal: 0.0 },
        0.08,
    );
    let target_b = EnvWeights { coastal: 0.0, highland: 0.0, arid: 1.0, cavern: 0.0, thermal: 0.0 };
    let mut prev = kernel.current.coastal;
    for _ in 0..8 {
        let cur = kernel.step_toward(target_b, 0.016).coastal;
        assert!((cur - prev).abs() < 0.1);
        prev = cur;
    }
    // Reverse mid-blend!
    let back = kernel.step_toward(
        EnvWeights { coastal: 1.0, highland: 0.0, arid: 0.0, cavern: 0.0, thermal: 0.0 },
        0.016,
    ).coastal;
    assert!((back - prev).abs() < 0.1, "mid-blend reversal must not snap");

    // 3. Animation blender handles interrupted crossfade & reverse playback.
    let mut anim = AnimationBlender::new(1);
    anim.transition_to(2, 4.0);
    anim.step(0.1);
    anim.transition_to(3, 4.0);
    anim.reverse = true;
    anim.step(0.05);
    assert!(anim.phase_a >= 0.0 && anim.phase_a < 1.0);
    assert!(anim.blend_alpha >= 0.0 && anim.blend_alpha <= 1.0);

    // 4. Pipeline culling, batching, shadow occlusion, reflections, resize & resource loss recovery.
    let mut pipe = LumenAionPipeline::new(320, 240, 2048, 8192, 8192);
    pipe.submit_light(AionLight { x: 40.0, y: 80.0, radius: 220.0, rgb: [1.0, 0.9, 0.7], intensity: 1.2 });
    // Visible sprite behind occluder.
    pipe.submit_sprite(SpriteSubmission { tex_id: 1, layer: 1, x: 160.0, y: 80.0, w: 24.0, h: 24.0, rgba: [0.8, 0.6, 0.4, 1.0], flags: 0 });
    // Visible sprite with same texture/layer (batches cleanly!).
    pipe.submit_sprite(SpriteSubmission { tex_id: 1, layer: 1, x: 190.0, y: 80.0, w: 24.0, h: 24.0, rgba: [0.7, 0.5, 0.3, 1.0], flags: 0 });
    // Off-screen sprite must be culled.
    pipe.submit_sprite(SpriteSubmission { tex_id: 2, layer: 2, x: 900.0, y: 900.0, w: 24.0, h: 24.0, rgba: [1.0, 1.0, 1.0, 1.0], flags: 0 });

    let quads_on = pipe.build_frame_packets(0.0, 0.0, avg, Some(150.0), &[(100.0, 50.0, 120.0, 130.0)], 0.016).to_vec();
    let img_on = pipe.rasterize_reference_rgba();
    assert_eq!(pipe.last_stats.culled_sprites, 1);
    assert_eq!(pipe.last_stats.draw_batches, 1);
    assert!(pipe.last_stats.shadowed_quads >= 1);
    assert!(pipe.last_stats.reflection_quads >= 1);
    assert!(pipe.last_stats.upload_bytes_used <= 8192);
    assert!(pipe.last_stats.resident_texture_bytes <= 8192);
    assert!(!quads_on.is_empty());

    // Effect toggle produces real pixel diff & fallback counter increments.
    pipe.config.water_reflections = false;
    pipe.config.parallax = false;
    pipe.clear_submissions();
    pipe.submit_light(AionLight { x: 40.0, y: 80.0, radius: 220.0, rgb: [1.0, 0.9, 0.7], intensity: 1.2 });
    pipe.submit_sprite(SpriteSubmission { tex_id: 1, layer: 1, x: 160.0, y: 80.0, w: 24.0, h: 24.0, rgba: [0.8, 0.6, 0.4, 1.0], flags: 0 });
    pipe.build_frame_packets(0.0, 0.0, avg, Some(150.0), &[], 0.016);
    let img_off = pipe.rasterize_reference_rgba();
    assert_ne!(img_on, img_off);
    assert!(pipe.last_stats.fallbacks_used >= 2);

    // Repeated resize & resource-loss recovery leave zero leaked residency bytes.
    pipe.handle_resize(640, 360, 90);
    pipe.handle_resize(360, 640, 270);
    assert_eq!(pipe.resize_count, 2);
    pipe.handle_resource_loss();
    assert_eq!(pipe.textures.resident_bytes(), 0);
    assert!(!pipe.textures.is_resident(1));
}
