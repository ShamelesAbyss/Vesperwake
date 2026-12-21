// SPDX-License-Identifier: Apache-2.0
use eidolith::resonance::{AudioChannel, AudioMixer};

#[test]
fn only_a_rendered_music_block_advances_the_witness() {
    let controls = AudioChannel::<8>::new();
    let mut mixer = AudioMixer::new(48000.);
    let mut stereo = [0.0; 512];
    controls.set_music_state(3, 0.37);
    assert_eq!(controls.rendered_music(), (0, 0, 0));
    mixer.render_from_channel(&controls, &mut stereo);
    let heard = controls.rendered_music();
    assert_eq!((heard.0, heard.1), (3, 37));
    assert!(heard.2 > 0 && heard.2 <= 256);
    assert!(stereo.iter().any(|sample| *sample != 0.));
    controls.set_paused(true);
    controls.set_music_state(1, 0.75);
    mixer.render_from_channel(&controls, &mut stereo);
    assert_eq!(controls.rendered_music(), heard);
    assert!(stereo.iter().all(|sample| *sample == 0.));
    controls.set_paused(false);
    controls.set_volumes(100, 0, 100, 100, false);
    mixer.render_from_channel(&controls, &mut stereo);
    assert_eq!(controls.rendered_music(), (1, 75, heard.2));
    controls.set_volumes(100, 100, 100, 100, false);
    mixer.render_from_channel(&controls, &mut stereo);
    assert_eq!(controls.rendered_music(), (1, 75, heard.2 + 256));
}
