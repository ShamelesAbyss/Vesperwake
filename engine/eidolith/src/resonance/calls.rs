// SPDX-License-Identifier: Apache-2.0
//! One short, positional voice per accepted WLD1 call. The host carries the
//! species from the same snapshot as the position. Crossing a region boundary
//! cannot change an attack or retune a call that is already playing.
use super::{next_noise_f32, SoundId, Voice};
use std::f32::consts::TAU;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Visitor(u8);

impl Visitor {
    pub(super) fn code(self) -> u8 {
        128 + self.0
    }
}

impl SoundId {
    pub fn visitor_call(code: u32) -> Option<Self> {
        match code {
            128..=167 => Some(Self::VisitorCall(Visitor((code - 128) as u8))),
            _ => None,
        }
    }
}

#[derive(Clone, Copy)]
enum Timbre {
    Whistle,
    Hoot,
    Rasp,
    Rattle,
    Purr,
    Wing,
    Chime,
    Breath,
}

use Timbre::*;

// (timbre, starting pitch, end pitch, arch, pulses). Each pair follows
// genesis::ecology::COMMUNITIES. Pitches are in Hz over one syllable.
type Phrase = (Timbre, i16, i16, i16, u8);
const PHRASES: [Phrase; 40] = [
    (Chime, 590, 820, 70, 2),
    (Purr, 138, 68, 41, 1), // orbit ray, void wyrm
    (Hoot, 320, 170, 46, 1),
    (Whistle, 1810, 720, 160, 2), // manta, needle kite
    (Whistle, 1540, 1930, 350, 4),
    (Rasp, 530, 215, 42, 1), // swift, wyvern
    (Whistle, 1140, 1360, 470, 3),
    (Chime, 242, 181, 68, 1), // finch, dragon
    (Wing, 220, 375, 90, 4),
    (Whistle, 1850, 620, 140, 1), // static moth, hawk
    (Chime, 476, 890, 88, 3),
    (Rattle, 720, 490, 110, 6), // skate, eel
    (Hoot, 158, 268, 54, 1),
    (Purr, 89, 61, 9, 2), // whale, leviathan
    (Purr, 285, 205, 76, 3),
    (Rasp, 411, 340, 75, 2), // candle frog, heron
    (Wing, 338, 316, 121, 3),
    (Whistle, 495, 865, 315, 1), // mirror moth, jackal
    (Breath, 540, 380, 160, 2),
    (Breath, 1640, 860, 176, 1), // hare, asp
    (Rasp, 373, 307, 138, 2),
    (Purr, 163, 104, 97, 1), // goat, lynx
    (Hoot, 197, 350, 32, 2),
    (Hoot, 291, 448, 158, 1), // deer, wolf
    (Hoot, 465, 321, 43, 2),
    (Rasp, 131, 83, 28, 1), // tuft owl, bear
    (Whistle, 2230, 1770, 490, 3),
    (Rattle, 510, 292, 61, 4), // vole, grub
    (Breath, 220, 321, 130, 1),
    (Rattle, 801, 530, 69, 5), // snail, crawler
    (Chime, 1740, 919, 382, 4),
    (Rattle, 1205, 736, 91, 3), // bat, crab
    (Whistle, 2580, 1120, 96, 5),
    (Rattle, 934, 250, 121, 7), // bat, spider
    (Rattle, 1981, 1472, 71, 6),
    (Chime, 285, 192, 5, 2), // beetle, sentinel
    (Rattle, 1541, 819, 151, 8),
    (Purr, 185, 84, 34, 3), // mite, worm
    (Breath, 831, 380, 101, 3),
    (Rasp, 96, 127, 63, 2), // salamander, demon
];

pub(super) fn sample(who: Visitor, v: &mut Voice, t: f32, rate: f32) -> f32 {
    let (color, start, end, arch, pulses) = PHRASES[who.0 as usize];
    let syllable = t * f32::from(pulses);
    let s = syllable.fract();
    let curve = 4.0 * s * (1.0 - s);
    let hz = f32::from(start) + f32::from(end - start) * s + f32::from(arch) * curve;
    let pitch = hz * (1.0 - 0.0625 * syllable.floor());
    v.phase = (v.phase + pitch.min(0.21 * rate) / rate).fract();
    let p = TAU * v.phase;
    let tone = p.sin();
    let noise = next_noise_f32(&mut v.rng_state);
    v.filtered_noise += 0.15 * (noise - v.filtered_noise);
    let body = match color {
        Whistle => tone * (0.84 + 0.16 * (t * TAU * 6.0).sin()),
        Hoot => 0.84 * tone + 0.16 * (2.0 * p).sin(),
        Rasp => 0.48 * tone + 0.26 * (3.0 * p).sin() + 0.75 * v.filtered_noise,
        Rattle => (0.62 * noise + 0.56 * tone) * (1.0 - s).powi(4),
        Purr => (0.75 * tone + 0.25 * (2.0 * p).sin()) * (0.71 + 0.29 * (t * TAU * 13.0).sin()),
        Wing => {
            (0.55 * tone + 0.31 * (2.0 * p).sin() + 0.20 * noise)
                * (0.6 + 0.4 * (t * TAU * 22.0).sin())
        }
        Chime => (0.76 * tone + 0.24 * (3.0 * p).sin()) * (1.0 - s),
        Breath => 0.25 * tone + 0.35 * noise + 0.74 * v.filtered_noise,
    };
    let attack = if matches!(color, Chime | Rattle) {
        38.0
    } else {
        8.0
    };
    body * (s * attack).min(1.0) * (1.0 - s) * (1.0 - 0.62 * t) * 0.31
}
