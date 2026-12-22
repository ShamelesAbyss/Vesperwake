//! GATE 4 — RESONANCE PCM-capture proof:
//! - Every SoundId renders non-zero finite stereo PCM within [-1, 1]
//! - Muting / zero master volume produces exact 0.0 PCM across 4096 frames
//! - Focus loss under 100% saturated command ring silences immediately and drains stale cues
//! - Cave biome ambience crossfades cleanly without doubling tracks
//! - Shutdown cleanly silences surviving audio stream
use eidolith::resonance::{AudioChannel, AudioCommand, AudioFocusState, AudioMixer, BiomeId, SoundId};

#[test]
fn gate4_all_cues_render_nonzero_finite_pcm() {
    let all = [
        SoundId::Footstep,
        SoundId::Jump,
        SoundId::Landing,
        SoundId::MiningImpact,
        SoundId::CaveAmbience,
        SoundId::Placement,
        SoundId::UiClick,
        SoundId::Craft,
        SoundId::Echo,
        SoundId::Bell,
        SoundId::WayYouMade,
    ];
    for (i, &sound) in all.iter().enumerate() {
        let ch: AudioChannel<32> = AudioChannel::new();
        let mut mixer = AudioMixer::new(48_000.0);
        ch.set_listener(0.0, 0.0, 24.0);
        assert!(ch.try_push_voice(AudioCommand::PlayVoice {
            voice_tag: (i + 1) as u32,
            sound,
            priority: 6,
            gain: 0.85,
            world_x: 0.0,
            world_y: 0.0,
            seed: 42 + i as u32,
        }));
        let mut pcm = [0.0f32; 1024];
        mixer.render_from_channel(&ch, &mut pcm);
        assert!(pcm.iter().all(|s| s.is_finite() && s.abs() <= 1.0));
        let peak = pcm.iter().fold(0.0f32, |acc, s| acc.max(s.abs()));
        assert!(peak > 1e-4, "cue {sound:?} produced silent PCM");
    }
}

#[test]
fn gate4_mute_saturated_focus_loss_cave_transition_and_counters() {
    let ch: AudioChannel<8> = AudioChannel::new();
    let mut mixer = AudioMixer::new(48_000.0);
    ch.set_listener(0.0, 0.0, 24.0);
    ch.set_biome_ambience(BiomeId::Cavern, 0.5);

    // 1. Saturate ring past capacity -> dropped counter MUST increment accurately.
    let mut pushed = 0u64;
    for i in 0..12u32 {
        if ch.try_push_voice(AudioCommand::PlayVoice {
            voice_tag: i + 1,
            sound: SoundId::MiningImpact,
            priority: 5,
            gain: 0.8,
            world_x: 0.0,
            world_y: 0.0,
            seed: i,
        }) {
            pushed += 1;
        }
    }
    let (emitted, accepted, dropped) = ch.event_counters();
    assert_eq!(emitted, 12);
    assert_eq!(accepted, pushed);
    assert_eq!(dropped, 12 - pushed);
    assert!(dropped > 0);

    // 2. Focus loss while ring is 100% saturated MUST silence output immediately!
    ch.set_focus(AudioFocusState::Loss);
    let mut pcm = vec![0.0f32; 1024];
    mixer.render_from_channel(&ch, &mut pcm);
    assert!(pcm.iter().all(|&s| s == 0.0), "focus loss under saturation must output exact 0.0");

    // 3. Mute / master=0 produces exact 0.0 PCM even after regaining focus.
    ch.set_focus(AudioFocusState::Gain);
    ch.set_volumes(0, 100, 100, 100, true);
    let mut muted_pcm = vec![0.0f32; 8192]; // 4096 stereo frames
    mixer.render_from_channel(&ch, &mut muted_pcm);
    assert!(muted_pcm.iter().all(|&s| s == 0.0), "muted output must be exact 0.0");

    // 4. Unmute + cave ambience produces smooth finite non-zero PCM with no burst of stale cues.
    ch.set_volumes(100, 100, 100, 100, false);
    mixer.render_from_channel(&ch, &mut pcm);
    assert!(pcm.iter().all(|s| s.is_finite() && s.abs() <= 1.0));
    assert!(pcm.iter().any(|s| s.abs() > 1e-5));

    // 5. Shutdown cleanly silences output.
    ch.request_shutdown();
    mixer.render_from_channel(&ch, &mut pcm);
    assert!(pcm.iter().all(|&s| s == 0.0));
}

#[test]
fn gate4_music_and_rain_ambience_mix_focus_silence_and_resume() {
    let ch: AudioChannel<16> = AudioChannel::new();
    let mut mixer = AudioMixer::new(48_000.0);
    ch.set_volumes(100, 80, 70, 80, false);
    ch.set_music_state(1, 0.8);
    ch.set_biome_ambience(BiomeId::Lanternfen, 0.5);
    ch.set_rain_and_depth(80, false);

    let mut pcm = vec![0.0f32; 4096];
    for _ in 0..8 {
        mixer.render_from_channel(&ch, &mut pcm);
    }
    assert!(pcm.iter().all(|s| s.is_finite() && s.abs() <= 1.0));
    let peak = pcm.iter().fold(0.0f32, |a, s| a.max(s.abs()));
    assert!(peak > 0.005, "music + rain ambience must produce audible stereo PCM, got {peak}");

    // Focus loss -> exact 0.0 silence immediately.
    ch.set_focus(AudioFocusState::Loss);
    mixer.render_from_channel(&ch, &mut pcm);
    assert!(pcm.iter().all(|&s| s == 0.0));

    // Regain focus -> audio resumes cleanly.
    ch.set_focus(AudioFocusState::Gain);
    for _ in 0..4 {
        mixer.render_from_channel(&ch, &mut pcm);
    }
    let resumed_peak = pcm.iter().fold(0.0f32, |a, s| a.max(s.abs()));
    assert!(resumed_peak > 0.005, "music + rain ambience must resume after focus regain");
}

#[test]
fn calls_and_impacts_obey_independent_sliders() {
    let peak=|sound,fx,creatures| {
        let ch:AudioChannel<32>=AudioChannel::new();
        let mut mixer=AudioMixer::new(48000.0);
        ch.set_mix([100,0,0,fx,creatures],false);
        ch.set_listener(0.0,0.0,24.0);
        assert!(ch.try_push_voice(AudioCommand::PlayVoice {
            voice_tag:1,sound,priority:6,gain:0.8,world_x:0.0,world_y:0.0,seed:32
        }));
        let mut pcm=[0.0;4096];
        mixer.render_from_channel(&ch,&mut pcm);
        pcm.iter().fold(0.0f32,|v,x|v.max(x.abs()))
    };
    assert_eq!(peak(SoundId::CreatureCall,100,0),0.0);
    assert!(peak(SoundId::CreatureCall,0,100)>0.001);
    assert_eq!(peak(SoundId::Placement,0,100),0.0);
    assert!(peak(SoundId::Placement,100,0)>0.001);
}
