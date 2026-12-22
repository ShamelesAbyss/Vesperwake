// SPDX-License-Identifier: Apache-2.0
//! Host listening test. One 600 ms stereo slot per native visitor kind,
//! starting at WLD1 kind 4. Writes raw 48 kHz signed 16-bit LE stereo.
use eidolith::genesis::ecology::COMMUNITIES;
use eidolith::resonance::{AudioChannel, AudioCommand, AudioMixer, SoundId};
use std::io::{self, Write};

fn main() -> io::Result<()> {
    let mut samples = io::BufWriter::new(std::fs::File::create(
        std::env::args_os()
            .nth(1)
            .expect("provide an output .s16le path"),
    )?);
    let channel = AudioChannel::<8>::new();
    let mut mixer = AudioMixer::new(48000.0);
    assert_eq!(COMMUNITIES.len(), 20);
    for (n, community) in COMMUNITIES.iter().enumerate() {
        assert_eq!(community.fauna.len(), 2);
        for (i, species) in community.fauna.iter().enumerate() {
            let offset = (n * 2 + i) as u32;
            let sound = SoundId::visitor_call(128 + offset).unwrap();
            println!("{}\t{:?}\t{}", offset + 4, community.habitat, species.name);
            assert!(channel.try_push_voice(AudioCommand::PlayVoice {
                voice_tag: offset + 1,
                sound,
                priority: 2,
                gain: 0.32,
                world_x: 0.0,
                world_y: 0.0,
                seed: 7434,
            }));
            let mut peak = 0.0_f32;
            for _ in 0..120 {
                let mut block = [0.0; 480];
                mixer.render_from_channel(&channel, &mut block);
                for x in block {
                    assert!(x.is_finite() && x.abs() < 1.0);
                    peak = peak.max(x.abs());
                    samples.write_all(&((x * 32767.0).round() as i16).to_le_bytes())?;
                }
            }
            assert!(peak > 0.001 && mixer.active_voice_count() == 0);
        }
    }
    samples.flush()
}
