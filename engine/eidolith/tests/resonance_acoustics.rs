//! Integration tests for RESONANCE terrain acoustics & WAV export.

use eidolith::resonance_acoustics::{
    synthesize_impact_stereo, trace_acoustic_path, write_pcm16_wav, ImpactTrigger,
    ACOUSTIC_SAMPLE_RATE,
};
use eidolith::worldforge::cosmogenesis::materials::CosmoMatter;
use std::fs;
use std::time::{SystemTime, UNIX_EPOCH};

fn rms(samples: &[f32]) -> f32 {
    let sum: f32 = samples.iter().map(|s| s * s).sum();
    (sum / samples.len() as f32).sqrt()
}

#[test]
fn occlusion_reduces_rms_and_cavern_increases_reverb_tail() {
    let trigger = ImpactTrigger {
        matter: CosmoMatter::Stone,
        speed: 14.0,
        source_x: 0,
        source_y: 0,
        listener_x: 10,
        listener_y: 0,
        seed: 77,
    };

    let open = trace_acoustic_path(0, 0, 10, 0, |_, y| {
        if y > 2 { CosmoMatter::Topsoil } else { CosmoMatter::Air }
    });
    let occluded = trace_acoustic_path(0, 0, 10, 0, |x, _| {
        if (3..=6).contains(&x) { CosmoMatter::Stone } else { CosmoMatter::Air }
    });
    let cavern = trace_acoustic_path(0, 0, 10, 0, |x, y| {
        if x.abs() >= 11 || y.abs() >= 3 { CosmoMatter::Basalt } else { CosmoMatter::Air }
    });

    assert_eq!(open.occluded_tiles, 0);
    assert!(occluded.occluded_tiles >= 3);
    assert!(occluded.occlusion_gain < open.occlusion_gain);
    assert!(occluded.brightness < open.brightness);
    assert!(cavern.enclosure > open.enclosure);

    let open_buf = synthesize_impact_stereo(trigger, open, 800);
    let occ_buf = synthesize_impact_stereo(trigger, occluded, 800);
    let cav_buf = synthesize_impact_stereo(trigger, cavern, 800);

    // Zero clipping / finite headroom guarantee
    for buf in [&open_buf, &occ_buf, &cav_buf] {
        assert!(buf.iter().all(|s| s.is_finite() && s.abs() <= 1.0));
    }

    assert!(rms(&occ_buf) < rms(&open_buf) * 0.5, "stone wall must strongly attenuate RMS");

    // Tail window (last 40% of clip) must hold more reverb energy in enclosed cavern
    let tail_start = (open_buf.len() * 6) / 10;
    assert!(
        rms(&cav_buf[tail_start..]) > rms(&open_buf[tail_start..]) * 1.5,
        "enclosed cavern must produce stronger reverb tail"
    );

    // Exact determinism across repeated invocations
    let open_buf_2 = synthesize_impact_stereo(trigger, open, 800);
    assert_eq!(open_buf, open_buf_2);
}

#[test]
fn wav_encoder_emits_valid_riff_wave_header_and_payload() {
    let trigger = ImpactTrigger {
        matter: CosmoMatter::Timber,
        speed: 9.0,
        source_x: 0,
        source_y: 0,
        listener_x: 2,
        listener_y: 0,
        seed: 42,
    };
    let path = trace_acoustic_path(0, 0, 2, 0, |_, _| CosmoMatter::Air);
    let buf = synthesize_impact_stereo(trigger, path, 250);

    let nanos = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
    let wav_path = std::env::temp_dir().join(format!("eidolith_test_{nanos}.wav"));
    write_pcm16_wav(&wav_path, &buf, ACOUSTIC_SAMPLE_RATE).expect("write wav");
    let bytes = fs::read(&wav_path).expect("read wav");
    let _ = fs::remove_file(&wav_path);

    assert_eq!(&bytes[0..4], b"RIFF");
    assert_eq!(&bytes[8..12], b"WAVE");
    assert_eq!(&bytes[12..16], b"fmt ");
    assert_eq!(&bytes[36..40], b"data");
    let expected_data_bytes = (buf.len() * 2) as u32;
    assert_eq!(u32::from_le_bytes([bytes[40], bytes[41], bytes[42], bytes[43]]), expected_data_bytes);
    assert_eq!(bytes.len(), 44 + expected_data_bytes as usize);
}

#[test]
fn bus_mixer_deduplicator_and_ambience_bed_behave_deterministically() {
    use eidolith::resonance_acoustics::{
        synthesize_ambience_bed, AudioBusId, AudioEventDeduplicator, BusMixer,
    };

    let bed = synthesize_ambience_bed(0.7, 0.5, 0.8, 400, 12345);
    assert!(bed.len() == (48_000 * 400 / 1000) * 2);
    assert!(bed.iter().all(|s| s.is_finite() && s.abs() <= 1.0));
    assert!(rms(&bed) > 0.005);

    let mut mixer = BusMixer::default();
    let mut master = vec![0.0f32; bed.len()];
    mixer.muted[AudioBusId::Ambience as usize] = true;
    mixer.mix_into(&mut master, AudioBusId::Ambience, &bed);
    assert!(master.iter().all(|&s| s == 0.0), "muted bus must contribute silence");

    mixer.muted[AudioBusId::Ambience as usize] = false;
    mixer.mix_into(&mut master, AudioBusId::Ambience, &bed);
    assert!(rms(&master) > 0.002);

    let mut dedup = AudioEventDeduplicator::new(16);
    assert!(dedup.admit(9001));
    assert!(!dedup.admit(9001), "duplicate event ID must be rejected on replay/reload");
    assert!(dedup.admit(9002));
}
