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
    ]
    .into_iter()
    .chain((128..=167).map(|code| eidolith::resonance::SoundId::visitor_call(code).unwrap()))
    {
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

#[test]
fn classic_arrival_and_reload_use_the_player_biome_without_replacing_moonwake() {
    use eidolith::runtime::{EidolithRuntime, EngineConfig};
    let render = |biome, track, restore, begin| {
        let mut game = EidolithRuntime::new(EngineConfig::default()).unwrap();
        let mut stream = game.take_audio_stream().unwrap();
        if begin {
            game.vesper_begin(-8);
            if restore {
                let prior = game.vesper_encode();
                game.vesper_decode(&prior).unwrap();
            }
        }
        let snapshot = game.vesper_encode();
        game.set_audio_volumes(100, 100, if track == 0 { 100 } else { 0 }, 0, false);
        game.set_ambience_state(biome, 0, biome == 2, 38);
        game.set_music_state(track, 45);
        let mut pcm = vec![0.0; 96_000];
        for block in pcm.chunks_mut(384) {
            stream.render_interleaved_stereo(block);
        }
        assert!(pcm.iter().all(|s| s.is_finite() && s.abs() < 0.5));
        assert!(pcm.iter().any(|s| s.abs() > 0.001));
        assert_eq!(game.vesper_encode(), snapshot);
        let mut muted = [1.0; 384];
        game.set_audio_volumes(100, 100, 100, 100, true);
        stream.render_interleaved_stereo(&mut muted);
        assert!(muted.iter().all(|s| *s == 0.0));
        pcm
    };
    let mut beds = Vec::<Vec<f32>>::new();
    for biome in 0..=2 {
        let bed = render(biome, 0, false, true);
        assert_eq!(bed, render(biome, 0, true, true));
        assert!(bed.chunks_exact(2).any(|lr| (lr[0] - lr[1]).abs() > 0.0001));
        for other in &beds {
            let energy = bed
                .iter()
                .zip(other)
                .map(|(a, b)| (a - b).powi(2))
                .sum::<f32>();
            assert!((energy / bed.len() as f32).sqrt() > 0.001);
        }
        beds.push(bed);
    }
    for track in 1..=4 {
        assert_eq!(
            render(1, track, false, true),
            render(1, track, false, false)
        );
    }
}

// Optional timing report in normal regression output. Measure the callback
// alone. Scheduling varies by host, so assert signal and pool invariants,
// never a machine-specific deadline.
#[test]
fn field_callback_stays_finite_under_repeated_full_pool_contacts() {
    use eidolith::genesis::Size;
    use eidolith::resonance::MAX_VOICES;
    use eidolith::runtime::{EidolithRuntime, EngineConfig};
    use eidolith::worldforge::WorldKey;
    use std::{hint::black_box, time::Instant};
    for burst in [0, 4, MAX_VOICES] {
        let mut game = EidolithRuntime::new(EngineConfig::default()).unwrap();
        let mut stream = game.take_audio_stream().unwrap();
        game.vesper_begin_continental(WorldKey {
            id: [13; 16],
            seed: 41,
            size: Size::Tiny,
        })
        .unwrap();
        game.set_music_state(3, 38);
        game.set_audio_volumes(90, 75, 72, 80, false);
        game.set_ambience_state(2, 35, true, 50);
        let snapshot = game.vesper_encode();
        let mut times = Vec::with_capacity(1536);
        let mut pcm = [0f32; 384];
        for i in 0..1600 {
            if i % 16 == 0 {
                for v in 0..burst {
                    assert!(game.play_gameplay_sound(
                        [StoneStep, MossStep, Landing, EarthStep][v % 4],
                        3,
                        0.45,
                        (v as i32 % 5 - 2) as f32,
                        (v as i32 % 3 - 1) as f32
                    ));
                }
            }
            let start = Instant::now();
            stream.render_interleaved_stereo(black_box(&mut pcm));
            let micros = start.elapsed().as_secs_f64() * 1e6;
            assert!(pcm.iter().all(|s| s.is_finite() && s.abs() <= 1.0));
            if i >= 64 {
                times.push(micros);
            }
        }
        assert_eq!(game.vesper_encode(), snapshot);
        assert_eq!(game.audio_event_counters().2, 0);
        times.sort_unstable_by(f64::total_cmp);
        println!(
            "192 frames, burst {burst}, callback microseconds p50={:.1} p95={:.1} p99={:.1}",
            times[768], times[1459], times[1520]
        );
    }
}

#[test]
fn visitor_call_codes_cannot_alias_another_sound() {
    for code in [0, 24, 27, 63, 99, 104, 127, 168, 384, u32::MAX] {
        assert!(eidolith::resonance::SoundId::visitor_call(code).is_none());
    }
}
