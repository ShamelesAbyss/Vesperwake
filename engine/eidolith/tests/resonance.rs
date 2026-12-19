use eidolith::resonance::{
    spatial_gains, AudioCommand, AudioCommandQueue, AudioFocusState, AudioMixer, BiomeId, SoundId,
    DEFAULT_SAMPLE_RATE, MAX_VOICES,
};

#[test]
fn deterministic_stereo_output_and_spsc_queue() {
    let run_once = || {
        let q: AudioCommandQueue<16> = AudioCommandQueue::new();
        assert!(q.try_push(AudioCommand::SetListener {
            world_x: 0.0,
            world_y: 0.0,
            hearing_radius: 20.0,
        }));
        assert!(q.try_push(AudioCommand::PlayVoice {
            voice_tag: 1,
            sound: SoundId::MiningImpact,
            priority: 5,
            gain: 0.8,
            world_x: 5.0,
            world_y: 0.0,
            seed: 12345,
        }));
        let mut mixer = AudioMixer::new(DEFAULT_SAMPLE_RATE);
        mixer.drain_queue(&q);
        assert!(q.is_empty());
        let mut buf = vec![0.0f32; 512];
        mixer.render_block(&mut buf);
        buf
    };

    let a = run_once();
    let b = run_once();
    assert_eq!(a, b);
    assert!(a.iter().any(|&s| s.abs() > 1e-4));
}

#[test]
fn spatial_attenuation_and_panning_are_symmetric() {
    let (ll, lr) = spatial_gains(-10.0, 0.0, 20.0);
    let (rl, rr) = spatial_gains(10.0, 0.0, 20.0);
    assert!(ll > lr);
    assert!(rr > rl);
    assert!((ll - rr).abs() < 1e-5);
    assert!((lr - rl).abs() < 1e-5);

    // Beyond hearing radius is strictly silent.
    assert_eq!(spatial_gains(25.0, 0.0, 20.0), (0.0, 0.0));
}

#[test]
fn voice_pool_is_bounded_and_steals_lower_priority() {
    let mut mixer = AudioMixer::new(DEFAULT_SAMPLE_RATE);
    for i in 0..(MAX_VOICES as u32) {
        mixer.apply_command(AudioCommand::PlayVoice {
            voice_tag: i,
            sound: SoundId::CaveAmbience,
            priority: 1,
            gain: 0.5,
            world_x: 0.0,
            world_y: 0.0,
            seed: i + 1,
        });
    }
    assert_eq!(mixer.active_voice_count(), MAX_VOICES);
    assert_eq!(mixer.stolen_voice_count(), 0);

    // Incoming lower-priority voice must NOT steal higher-priority voices.
    mixer.apply_command(AudioCommand::PlayVoice {
        voice_tag: 999,
        sound: SoundId::Footstep,
        priority: 0,
        gain: 0.5,
        world_x: 0.0,
        world_y: 0.0,
        seed: 77,
    });
    assert_eq!(mixer.stolen_voice_count(), 0);

    // Higher-priority voice steals one slot while staying bounded to MAX_VOICES.
    mixer.apply_command(AudioCommand::PlayVoice {
        voice_tag: 1000,
        sound: SoundId::Jump,
        priority: 9,
        gain: 0.9,
        world_x: 0.0,
        world_y: 0.0,
        seed: 88,
    });
    assert_eq!(mixer.active_voice_count(), MAX_VOICES);
    assert_eq!(mixer.stolen_voice_count(), 1);
}

#[test]
fn audio_focus_ducks_silences_and_recovers_without_nan_or_inf() {
    let mut mixer = AudioMixer::new(DEFAULT_SAMPLE_RATE);
    mixer.apply_command(AudioCommand::SetBiomeAmbience {
        biome: BiomeId::Cavern,
        target_gain: 1.0,
    });
    // Inject extreme/non-finite inputs to verify strict sanitization and soft clipping.
    mixer.apply_command(AudioCommand::PlayVoice {
        voice_tag: 1,
        sound: SoundId::Landing,
        priority: 5,
        gain: f32::NAN,
        world_x: f32::INFINITY,
        world_y: f32::NEG_INFINITY,
        seed: 9,
    });
    let mut buf = vec![0.0f32; 4096];
    mixer.render_block(&mut buf);
    assert!(buf.iter().all(|s| s.is_finite() && s.abs() <= 1.0));

    mixer.apply_command(AudioCommand::SetFocusState(AudioFocusState::Duck));
    for _ in 0..4 {
        mixer.render_block(&mut buf);
    }
    assert!(mixer.focus_gain() < 0.4 && mixer.focus_gain() > 0.15);

    mixer.apply_command(AudioCommand::SetFocusState(AudioFocusState::Loss));
    for _ in 0..6 {
        mixer.render_block(&mut buf);
    }
    assert!(mixer.focus_gain() < 0.05);

    mixer.apply_command(AudioCommand::SetFocusState(AudioFocusState::Gain));
    for _ in 0..6 {
        mixer.render_block(&mut buf);
    }
    assert!(mixer.focus_gain() > 0.9);
    assert_eq!(mixer.sanitized_sample_count(), 0);
}
