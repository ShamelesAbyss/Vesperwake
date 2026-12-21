// SPDX-License-Identifier: Apache-2.0
use eidolith::resonance::{AudioChannel, AudioCommand, AudioMixer, SoundId::*};

#[test]
fn all_field_accents_roundtrip_and_respect_sfx() {
    let mut signatures = std::collections::BTreeSet::new();
    for sound in [
        MossStep,
        EarthStep,
        StoneStep,
        Swing,
        Arrow,
        Parry,
        CreatureCall,
        PackClasp,
        Axe,
        Hurt,
    ] {
        let c = AudioChannel::<8>::new();
        let mut m = AudioMixer::new(48000.0);
        let cmd = AudioCommand::PlayVoice {
            voice_tag: 1,
            sound,
            priority: 5,
            gain: 0.8,
            world_x: 4.0,
            world_y: 0.0,
            seed: 7434,
        };
        assert!(c.try_push_voice(cmd));
        assert_eq!(c.command_queue().try_pop(), Some(cmd));
        assert!(c.try_push_voice(cmd));
        let mut pcm = vec![0.0; 48000];
        m.render_from_channel(&c, &mut pcm);
        assert!(pcm.iter().all(|v| v.is_finite() && v.abs() <= 1.0));
        let energy = |side| pcm.iter().skip(side).step_by(2).map(|s| s * s).sum::<f32>();
        assert!(energy(0) > 0.01 && energy(1) > energy(0), "{sound:?}");
        assert!(signatures.insert(energy(1).to_bits()), "{sound:?}");
        assert_eq!(m.active_voice_count(), 0);
        c.set_volumes(100, 100, 100, 0, false);
        assert!(c.try_push_voice(cmd));
        m.render_from_channel(&c, &mut pcm);
        assert!(pcm.iter().all(|v| *v == 0.0));
    }
}

#[test]
fn real_continental_adoption_matches_the_scene_regardless_of_save_or_seed() {
    use eidolith::genesis::Size;
    use eidolith::runtime::{EidolithRuntime, EngineConfig};
    use eidolith::worldforge::WorldKey;
    for seed in [8, 41, -764] {
        let mut game = EidolithRuntime::new(EngineConfig::default()).unwrap();
        let mut stream = game.take_audio_stream().unwrap();
        game.vesper_begin_continental(WorldKey {
            id: [12; 16],
            seed,
            size: Size::Small,
        })
        .unwrap();
        let saved = game.vesper_encode();
        let field = game.vesper().field_frame();
        assert!((1..=23).contains(&field[10]));
        game.set_music_state(1, 45);
        game.set_audio_volumes(100, 100, 0, 0, false);
        let mut a = vec![0.0; 48000];
        stream.render_interleaved_stereo(&mut a);
        assert!(a.iter().any(|s| s.abs() > 0.001));
        assert_eq!(game.vesper_encode(), saved);
        game.vesper_decode(&saved).unwrap();
        assert_eq!(game.vesper().field_frame()[10], field[10]);
        let mut b = vec![0.0; a.len()];
        stream.render_interleaved_stereo(&mut b);
        assert_eq!(game.vesper_encode(), saved);
        assert_eq!(&a[a.len() - 500..], &b[b.len() - 500..]);
    }
}
