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

#[test]
fn wait_free_spsc_queue_preserves_exact_fifo_across_two_threads() {
    use std::sync::Arc;
    use std::thread;

    const TOTAL: u32 = 20_000;
    let queue = Arc::new(AudioCommandQueue::<64>::new());
    let q_prod = Arc::clone(&queue);

    let producer = thread::spawn(move || {
        for i in 0..TOTAL {
            let cmd = AudioCommand::PlayVoice {
                voice_tag: i,
                sound: SoundId::Footstep,
                priority: (i % 8) as u8,
                gain: 0.5,
                world_x: i as f32 * 0.25,
                world_y: -(i as f32) * 0.125,
                seed: i.wrapping_mul(2654435761),
            };
            while !q_prod.try_push(cmd) {
                thread::yield_now();
            }
        }
    });

    let mut received = 0u32;
    while received < TOTAL {
        if let Some(cmd) = queue.try_pop() {
            match cmd {
                AudioCommand::PlayVoice {
                    voice_tag,
                    priority,
                    world_x,
                    world_y,
                    seed,
                    ..
                } => {
                    assert_eq!(voice_tag, received);
                    assert_eq!(priority, (received % 8) as u8);
                    assert_eq!(world_x, received as f32 * 0.25);
                    assert_eq!(world_y, -(received as f32) * 0.125);
                    assert_eq!(seed, received.wrapping_mul(2654435761));
                }
                other => panic!("unexpected command: {other:?}"),
            }
            received += 1;
        } else {
            thread::yield_now();
        }
    }

    producer.join().unwrap();
    assert!(queue.is_empty());
}

#[test]
fn saturated_queue_still_delivers_focus_loss_pause_stop_all_and_shutdown() {
    use eidolith::resonance::AudioChannel;

    let ch = AudioChannel::<4>::new();
    let mut mixer = AudioMixer::new(DEFAULT_SAMPLE_RATE);

    // Fill transient SPSC ring to 100% capacity.
    for i in 0..4u32 {
        assert!(ch.try_push_voice(AudioCommand::PlayVoice {
            voice_tag: i,
            sound: SoundId::CaveAmbience,
            priority: 5,
            gain: 0.9,
            world_x: 0.0,
            world_y: 0.0,
            seed: i + 1,
        }));
    }
    assert!(!ch.try_push_voice(AudioCommand::PlayVoice {
        voice_tag: 99,
        sound: SoundId::Jump,
        priority: 9,
        gain: 1.0,
        world_x: 0.0,
        world_y: 0.0,
        seed: 99,
    }));

    // Essential focus loss MUST take effect immediately even while queue is full.
    ch.set_focus(AudioFocusState::Loss);
    let mut buf = vec![1.0f32; 256];
    mixer.render_from_channel(&ch, &mut buf);
    assert!(buf.iter().all(|&s| s == 0.0));

    // Regain focus, start sound, verify pause silences immediately.
    ch.set_focus(AudioFocusState::Gain);
    assert!(ch.try_push_voice(AudioCommand::PlayVoice {
        voice_tag: 200,
        sound: SoundId::MiningImpact,
        priority: 5,
        gain: 0.9,
        world_x: 0.0,
        world_y: 0.0,
        seed: 200,
    }));
    mixer.render_from_channel(&ch, &mut buf);
    assert!(buf.iter().any(|&s| s.abs() > 1e-4));

    ch.set_paused(true);
    mixer.render_from_channel(&ch, &mut buf);
    assert!(buf.iter().all(|&s| s == 0.0));

    // Stop-all clears active voices.
    ch.set_paused(false);
    ch.stop_all();
    mixer.render_from_channel(&ch, &mut buf);
    assert_eq!(mixer.active_voice_count(), 0);

    // Shutdown permanently silences and sets is_shut_down().
    ch.request_shutdown();
    mixer.render_from_channel(&ch, &mut buf);
    assert!(mixer.is_shut_down());
    assert!(buf.iter().all(|&s| s == 0.0));
}

#[test]
fn water_loop_follows_listener_volume_and_focus() {
    use eidolith::resonance::AudioChannel;
    let ch = AudioChannel::<8>::new();
    let mut mixer = AudioMixer::new(DEFAULT_SAMPLE_RATE);
    let mut pcm = [0.0; 1024];
    ch.set_listener(0.5, 8.5, 24.0);
    ch.set_volumes(100, 0, 0, 100, false);
    ch.waterworks(-12, 8, 60, false);
    mixer.render_from_channel(&ch, &mut pcm);
    let left: f32 = pcm.chunks_exact(2).map(|p| p[0].abs()).sum();
    let right: f32 = pcm.chunks_exact(2).map(|p| p[1].abs()).sum();
    assert!(left > right && right > 0.0);
    assert_eq!(ch.rendered_water(), (2, 60, 1, 512));
    for muted in 0..4 {
        ch.set_focus(if muted == 0 {
            AudioFocusState::Loss
        } else {
            AudioFocusState::Gain
        });
        ch.set_paused(muted == 1);
        ch.set_volumes(100, 0, 0, if muted == 2 { 0 } else { 100 }, false);
        ch.set_listener(if muted == 3 { 80.5 } else { 0.5 }, 8.5, 24.0);
        mixer.render_from_channel(&ch, &mut pcm);
        assert!(pcm.iter().all(|x| *x == 0.0));
        assert_eq!(ch.rendered_water(), (0, 0, 0, 512));
    }
    ch.set_listener(0.5, 8.5, 24.0);
    ch.waterworks(-12, 8, 15, false);
    mixer.render_from_channel(&ch, &mut pcm);
    assert_eq!(ch.rendered_water(), (2, 15, 1, 1024));
    assert_eq!(mixer.active_voice_count(), 1);
}

#[test]
fn wheel_cadence_counts_eight_paddles_per_revolution() {
    use eidolith::resonance::AudioChannel;
    for (rpm, paddles) in [(60, 8), (15, 2)] {
        let ch = AudioChannel::<8>::new();
        let mut mixer = AudioMixer::new(DEFAULT_SAMPLE_RATE);
        ch.waterworks(0, 0, rpm, false);
        let mut pcm = vec![0.0; 96000];
        mixer.render_from_channel(&ch, &mut pcm);
        let envelope: Vec<_> = pcm
            .chunks_exact(1200)
            .map(|b| b.iter().map(|x| x.abs()).sum::<f32>())
            .collect();
        let peak = envelope.iter().copied().fold(0.0f32, f32::max);
        let peaks = envelope.into_iter().fold((0, false), |(count, high), v| {
            if v > 0.75 * peak && !high {
                (count + 1, true)
            } else if v < 0.5 * peak {
                (count, false)
            } else {
                (count, high)
            }
        });
        assert_eq!(peaks.0, paddles);
    }
}

#[test]
fn stop_discards_only_queued_impacts_from_the_old_session() {
    use eidolith::resonance::AudioChannel;
    let ch = AudioChannel::<8>::new();
    let mut mixer = AudioMixer::new(DEFAULT_SAMPLE_RATE);
    let mut pcm = [0.0; 1024];
    let strike = |sound| AudioCommand::PlayVoice {
        voice_tag: 71,
        sound,
        priority: 5,
        gain: 0.7,
        world_x: 0.0,
        world_y: 0.0,
        seed: 77,
    };
    assert!(ch.try_push_voice(strike(SoundId::EarthCut)));
    ch.stop_all();
    assert!(ch.try_push_voice(strike(SoundId::VeinBreak)));
    mixer.render_from_channel(&ch, &mut pcm);
    assert_eq!(mixer.active_voice_count(), 1);
    let mut reference = AudioMixer::new(DEFAULT_SAMPLE_RATE);
    let mut expected = [0.0; 1024];
    reference.apply_command(strike(SoundId::VeinBreak));
    reference.render_block(&mut expected);
    assert_eq!(pcm, expected);
}
