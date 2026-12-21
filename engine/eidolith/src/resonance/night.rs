// SPDX-License-Identifier: Apache-2.0
//! Two fixed instrument banks exchange one score on phrase changes. The
//! callback reads a single published observation and never touches a world.
use super::{AudioChannel, Ordering};

const NIGHT: u32 = 1 << 8;
const ROOF: u32 = 1 << 9;
const DUEL: u32 = 1 << 10;

impl<const N: usize> AudioChannel<N> {
    pub(crate) fn set_scene(&self, region: u8, night: bool, sheltered: bool, duel: bool) {
        let word = u32::from(region)
            | (u32::from(night) * NIGHT)
            | (u32::from(sheltered) * ROOF)
            | (u32::from(duel) * DUEL);
        self.scene.store(word, Ordering::Release);
    }
}

// Region rows follow TRL1. Root in Hz, eighth notes per minute, sixteen-note
// rest mask and contour. Each four-bar phrase ends with the contour reversed.
const PARTS: [(f32, u16, u16, usize); 24] = [
    (146.83, 120, 0x0414, 0), // Legacy
    (146.83, 138, 0x8524, 0), // Lanternfen
    (164.81, 168, 0x228a, 1), // Windgrass
    (196.00, 112, 0x12a0, 2), // Cloudpine
    (220.00, 104, 0xa54a, 3), // Rimepeak
    (146.83, 184, 0x8844, 4), // Sunscar
    (164.81, 152, 0x4252, 5), // Vitrial Steppe
    (110.00, 126, 0x5492, 4), // Dreadtide
    (130.81, 114, 0x258a, 2), // Auroral Sea
    (123.47, 132, 0x4c46, 1), // Rootlands
    (174.61, 166, 0x9320, 3), // Sporewood
    (110.00, 116, 0x8a58, 4), // Hollow Deeps
    (246.94, 158, 0xaa40, 5), // Crystal Vault
    (130.81, 123, 0x385a, 1), // Buried Ages
    (98.00, 108, 0xa94a, 3),  // Abyssal Crust
    (103.83, 190, 0x2450, 4), // Infernum
    (196.00, 146, 0xa128, 0), // Cloudgardens
    (220.00, 176, 0x4822, 1), // Zephyr Isles
    (164.81, 160, 0x111a, 2), // Empyrean Cities
    (123.47, 188, 0x50a4, 5), // Thunderwreath
    (233.08, 109, 0x9526, 3), // Astral Frontier
    (116.54, 131, 0x5aad, 0), // Flooded clay
    (103.83, 146, 0x2416, 4), // Sand galleries
    (207.65, 154, 0x4a8c, 5), // Crystal shale
];
const NOTES: [[usize; 8]; 6] = [
    [0, 2, 4, 5, 4, 2, 1, 2],
    [2, 4, 1, 2, 0, 1, 2, 4],
    [5, 4, 2, 1, 4, 2, 0, 2],
    [0, 5, 4, 5, 2, 1, 4, 2],
    [0, 1, 3, 2, 1, 2, 3, 1],
    [4, 2, 5, 4, 0, 2, 1, 4],
];
const SCALE: [f32; 6] = [1.0, 1.125, 1.2, 1.333333, 1.5, 1.8];

#[inline]
fn wave(phase: &mut f32, step: f32) -> f32 {
    *phase += step;
    if *phase >= 1.0 {
        *phase -= 1.0;
    }
    let x = *phase * 2.0 - 1.0;
    x * (4.0 - 4.0 * x.abs())
}

#[derive(Default)]
struct Part {
    key: u32,
    phase: [f32; 6],
    meter: f32,
    index: usize,
    step: f32,
    root: f32,
    melody: f32,
    chord: f32,
    rests: u16,
    shape: usize,
}
impl Part {
    fn start(key: u32, rate: f32) -> Self {
        let region = (key & 255).min(23) as usize;
        let (mut root, mut tempo, mut rests, mut shape) = PARTS[region];
        let track = key >> 16;
        if region == 0 {
            root = match track {
                2 => 164.81,
                3 => 130.81,
                4 => 110.0,
                _ => root,
            };
        }
        if key & DUEL != 0 {
            tempo = 236;
            root *= 0.75;
            rests = 0x2024;
            shape = 4;
        } else if track == 3 || track == 4 {
            root *= 0.75;
            tempo = tempo * 4 / 5;
            rests |= 0x2288;
        }
        let mut p = Self {
            key,
            root: root / rate,
            step: f32::from(tempo) / (60.0 * rate),
            rests,
            shape,
            ..Self::default()
        };
        p.tune();
        p
    }
    fn tune(&mut self) {
        let i = self.index;
        let bar = i / 8;
        self.chord = self.root * [1.0, 1.0, 0.8, 0.75, 1.0, 1.2, 0.8, 0.75][bar % 8];
        let degree = NOTES[self.shape][if bar % 4 == 3 { 7 - i % 8 } else { i % 8 }];
        self.melody = if self.rests & (1 << (i % 16)) != 0 {
            0.0
        } else {
            self.chord * SCALE[degree] * if bar % 4 == 2 { 3.0 } else { 2.0 }
        };
    }
    #[inline]
    fn sample(&mut self) -> (f32, f32) {
        self.meter += self.step;
        if self.meter >= 1.0 {
            self.meter -= 1.0;
            self.index = (self.index + 1) & 63;
            self.tune();
        }
        let t = self.meter;
        let envelope = (t * 15.0).min(1.0) * (1.0 - t) * (1.0 - t);
        let bass = wave(&mut self.phase[0], self.chord * 0.5);
        let root = wave(&mut self.phase[1], self.chord);
        let fifth = wave(&mut self.phase[2], self.chord * 1.501);
        let note = if self.melody > 0.0 {
            let a = wave(&mut self.phase[3], self.melody);
            // Hollow flute in the fen, plucked wire on the plains, bowed
            // glass in the pines and a short bell in frozen and crystal rooms.
            let (ratio, color, attack) = match self.shape {
                0 => (2.0, 0.13, 7.0),
                1 => (3.0, 0.23, 24.0),
                2 => (1.005, 0.32, 3.2),
                3 => (2.74, 0.42, 16.0),
                4 => (1.5, 0.37, 9.0),
                _ => (2.003, 0.35, 12.0),
            };
            let b = wave(&mut self.phase[4], self.melody * ratio);
            (a + b * envelope * color) * (t * attack).min(1.0) * (1.0 - t) * (1.0 - t)
        } else {
            0.0
        };
        let pulse = if self.key & DUEL != 0 && self.index % 2 == 0 {
            wave(&mut self.phase[5], self.root * (0.45 + envelope * 0.65)) * envelope * 0.11
        } else {
            0.0
        };
        let bed = bass * 0.037 + root * 0.022 + pulse;
        (
            bed + fifth * 0.019 + note * 0.073,
            bed + fifth * 0.026 + note * 0.051,
        )
    }
}

#[derive(Default)]
pub(super) struct Score {
    active: Part,
    old: Part,
    fade: f32,
    step: f32,
}
impl Score {
    pub(super) fn prepare(&mut self, scene: u32, track: u8, rate: f32) {
        if track == 0 {
            return;
        }
        let key = scene & (255 | DUEL) | (u32::from(track) << 16);
        if key == self.active.key {
            return;
        }
        // Never accumulate voices on rapid boundary crossings. Let the
        // current pair finish its exchange before accepting another cue.
        if self.old.key != 0 && self.fade < 1.0 {
            return;
        }
        self.old = std::mem::replace(&mut self.active, Part::start(key, rate));
        self.step = if key & DUEL != 0 {
            3.0 / rate
        } else {
            1.25 / rate
        };
        self.fade = if self.old.key == 0 { 1.0 } else { 0.0 };
    }
    #[inline]
    pub(super) fn sample(&mut self) -> (f32, f32) {
        let (a, b) = self.active.sample();
        if self.fade >= 1.0 {
            return (a, b);
        }
        let (c, d) = self.old.sample();
        self.fade = (self.fade + self.step).min(1.0);
        (c + (a - c) * self.fade, d + (b - d) * self.fade)
    }
}

// Sparse local motifs over the shared weather bed. A new interval and
// tuning are drawn from the mixer's existing noise once per gesture.
#[derive(Default)]
struct Accent {
    id: u32,
    clock: f32,
    pitch: f32,
    speed: f32,
    a: f32,
    b: f32,
}

impl Accent {
    fn sample(
        &mut self,
        hz: f32,
        noise: f32,
        rustle: f32,
        gust: f32,
        open: f32,
        night: f32,
    ) -> f32 {
        if self.speed == 0.0 || self.clock >= 1.0 {
            self.clock = 0.0;
            let (pitch, speed) = match self.id {
                1 => (370.0, 0.33),   // double reed
                2 => (230.0, 0.62),   // grass heads
                3 => (1460.0, 0.25),  // pine bird
                4 => (520.0, 0.17),   // snow whistle
                5 => (96.0, 0.25),    // dune hiss
                6 => (715.0, 0.30),   // glass
                7 => (64.0, 0.18),    // undertow
                8 => (184.0, 0.14),   // sea song
                9 => (128.0, 0.33),   // roots knocking
                10 => (430.0, 0.56),  // seed pods
                11 => (86.0, 0.20),   // shaft
                12 => (1140.0, 0.29), // crystal
                13 => (305.0, 0.27),  // loose masonry
                14 => (53.0, 0.19),   // deep pressure
                15 => (82.0, 1.75),   // ember bursts
                16 => (2140.0, 0.42), // garden bird
                17 => (395.0, 0.13),  // thermal
                18 => (660.0, 0.23),  // wind wires
                19 => (118.0, 0.24),  // squall
                20 => (880.0, 0.16),  // high bells
                21 => (290.0, 0.75),  // bubbles
                22 => (155.0, 0.46),  // sand falls
                23 => (985.0, 0.54),  // thin shale
                _ => return 0.0,
            };
            self.pitch = pitch * (1.0 + 0.06 * noise);
            self.speed = speed * (1.0 + 0.22 * noise);
        }
        self.clock += self.speed * hz;
        let t = self.clock.min(1.0);
        let rise = (t * 90.0).min(1.0);
        let arch = 4.0 * t * (1.0 - t);
        let strike = rise * (1.0 - t) * (1.0 - t);
        let step = hz * self.pitch;
        let level = if matches!(self.id, 11..=15 | 21..=23) {
            1.0
        } else {
            open
        };
        let signal = match self.id {
            1 | 3 | 16 => {
                // Two answering calls with a rising pitch and a long gap.
                let p = (1.0 - (t * 18.0 - 1.0).abs()).max(0.0);
                let q = (1.0 - (t * 14.0 - 3.0).abs()).max(0.0);
                let call = wave(&mut self.a, step * (0.90 + 0.20 * p + 0.35 * q));
                let light = if self.id == 1 {
                    0.75 + 0.25 * night
                } else {
                    1.0 - night
                };
                call * (p * p + q * q * 0.75) * 0.031 * light
            }
            2 | 5 | 22 => {
                let grain = wave(&mut self.a, step * (0.8 + gust)).abs();
                (noise * 0.018 + rustle * 0.068 + grain * rustle * 0.12) * arch * (0.5 + gust)
            }
            4 | 8 | 11 | 14 | 17 | 19 => {
                let breath = wave(&mut self.a, step * (0.96 + 0.09 * arch + gust * 0.06));
                (breath * 0.021 + rustle * 0.047) * arch * arch * (0.42 + gust)
            }
            6 | 12 | 18 | 20 | 23 => {
                let primary = wave(&mut self.a, step);
                let glint = wave(&mut self.b, step * 2.41);
                (primary * 0.018 + glint * 0.011 * strike) * strike
            }
            7 => wave(&mut self.a, step * (1.1 - 0.2 * t)) * arch * 0.025,
            9 | 10 | 13 | 21 => {
                let tap = rise * (1.0 - t * 7.0).max(0.0);
                let knock = wave(&mut self.a, step * (1.0 + t * 1.7));
                (knock * 0.032 + rustle * 0.055) * tap * tap
            }
            15 => {
                let snap = rise * (1.0 - t * 11.0).max(0.0);
                wave(&mut self.a, step) * strike * 0.022 + noise * snap * snap * 0.085
            }
            _ => 0.0,
        };
        level * signal
    }
}

#[derive(Default)]
pub(super) struct Air {
    accent: Accent,
    tail: Accent,
    exchange: f32,
    scene: u32,
    wind: f32,
    surf: f32,
    gust: f32,
    breeze: f32,
    storm: f32,
    rumble: f32,
    drop: f32,
    ripple: f32,
    cover: f32,
    night: f32,
    insect: f32,
    pulse: f32,
    sea: f32,
    leaves: f32,
    stream: f32,
    hollow: f32,
    drip: f32,
    drip_pitch: f32,
}

impl Air {
    #[inline]
    pub(super) fn sample(
        &mut self,
        scene: u32,
        hz: f32,
        noise: f32,
        wet: f32,
        cave: bool,
    ) -> (f32, f32) {
        let id = scene & 255;
        if self.scene != scene {
            // A long roll about ten seconds into the first wet passage.
            if self.scene == 0 {
                self.storm = 0.64;
            }
            self.scene = scene;
        }
        let slow = hz * 3.5;
        let smooth =
            |state: &mut f32, target: bool| *state += (f32::from(u8::from(target)) - *state) * slow;
        smooth(&mut self.sea, matches!(id, 7 | 8));
        smooth(&mut self.leaves, matches!(id, 1..=3 | 9 | 10 | 16));
        smooth(&mut self.stream, matches!(id, 1 | 21));
        smooth(&mut self.cover, scene & ROOF != 0);
        smooth(&mut self.night, scene & NIGHT != 0);
        let gust = wave(&mut self.gust, hz * 0.073) * 0.5 + 0.5;
        let swell = wave(&mut self.surf, hz * 0.157) * 0.5 + 0.5;
        self.wind += (noise - self.wind) * 0.054;
        self.breeze += (noise - self.breeze) * 0.23;
        let rustle = self.breeze - self.wind;
        let open = if cave { 0.04 } else { 1.0 - self.cover * 0.85 };
        let trees = self.leaves * rustle * 0.083;
        let wind = (self.wind * 0.12 + trees) * (0.24 + 0.76 * gust) * open;
        let sea = self.sea * swell * swell * (self.wind * 0.18 + self.breeze * 0.085) * open;
        let current = wave(&mut self.ripple, hz * (553.0 + 205.0 * self.wind));
        let flow = self.stream * (rustle * 0.059 + current * 0.012 * swell);
        let cricket = wave(&mut self.insect, hz * (2720.0 + 51.0 * gust));
        let tick = wave(&mut self.pulse, hz * 5.7).max(0.0);
        let chirp = self.night * self.leaves * open * cricket * tick * tick * gust * 0.016;
        let thunder = if wet > 0.001 {
            self.storm += hz * 0.036;
            if self.storm >= 1.0 {
                self.storm -= 1.0;
            }
            self.rumble += (noise - self.rumble) * 0.007;
            let peak = (1.0 - (self.storm - 0.07).abs() * 14.0).max(0.0);
            self.rumble * peak * 0.66 * (0.3 + 0.7 * open) * wet
        } else {
            0.0
        };
        // Open foliage hisses, roofed rain thuds. No ticks or mutations here.
        self.drop += (noise - self.drop) * 0.11;
        let rain = wet * (self.drop * 0.11 + rustle * (0.06 + self.leaves * 0.06) * open);
        let tunnel = if cave {
            let air = wave(
                &mut self.hollow,
                hz * (49.0 + 1.35 * gust + id as f32 * 0.57),
            );
            self.drip += hz * (0.21 + 0.19 * swell);
            if self.drip >= 1.0 {
                self.drip -= 1.0;
            }
            let peak = (1.0 - self.drip * 12.0).max(0.0);
            let ring = wave(&mut self.drip_pitch, hz * (750.0 + 130.0 * peak));
            air * 0.026 * (0.55 + 0.45 * swell)
                + ring * peak * peak * (self.drip * 600.0).min(1.0) * 0.048
        } else {
            0.0
        };
        // Two fixed voices even if the player oscillates across a boundary.
        // Preserve the gesture across day, weather and battle changes.
        if self.accent.id != id && (self.tail.id == 0 || self.exchange >= 1.0) {
            self.tail = std::mem::replace(
                &mut self.accent,
                Accent {
                    id,
                    ..Accent::default()
                },
            );
            self.exchange = if self.tail.id == 0 { 1.0 } else { 0.0 };
        }
        let mut accent = self
            .accent
            .sample(hz, noise, rustle, gust, open, self.night);
        if self.exchange < 1.0 {
            let old = self.tail.sample(hz, noise, rustle, gust, open, self.night);
            self.exchange = (self.exchange + hz * 2.5).min(1.0);
            accent = old + (accent - old) * self.exchange;
        }
        let bed = wind + sea + thunder + flow + rain + tunnel;
        (
            bed + chirp + accent * 0.78,
            bed + wind * 0.15 - sea * 0.16 + chirp * 0.63 + accent,
        )
    }
}

/// One diffuse mono delay line, two asymmetric taps in stereo. The ring is
/// allocated once at mixer construction. Reset by invalidating the read span.
pub(super) struct Room {
    delay: Box<[f32]>,
    index: usize,
    used: usize,
    a: usize,
    b: usize,
    feedback: f32,
}
impl Room {
    pub(super) fn new(rate: f32) -> Self {
        Self {
            delay: vec![0.0; 4096].into_boxed_slice(),
            index: 0,
            used: 0,
            a: (rate * 0.043).min(3071.0) as usize,
            b: (rate * 0.073).min(4095.0) as usize,
            feedback: 0.0,
        }
    }
    pub(super) fn clear(&mut self) {
        self.used = 0;
        self.feedback = 0.0;
    }
    #[inline]
    pub(super) fn process(&mut self, left: f32, right: f32) -> (f32, f32) {
        let read = |n| {
            if self.used >= n {
                self.delay[(self.index + 4096 - n) & 4095]
            } else {
                0.0
            }
        };
        let a = read(self.a);
        let b = read(self.b);
        self.feedback += (0.3 * a + 0.25 * b - self.feedback) * 0.43;
        self.delay[self.index] = ((left + right) * 0.5 + self.feedback).clamp(-1.0, 1.0);
        self.index = (self.index + 1) & 4095;
        self.used = (self.used + 1).min(4096);
        (a * 0.21 + b * 0.09, b * 0.22 + a * 0.08)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::resonance::{AudioCommand, AudioMixer, BiomeId, SoundId};

    fn pcm(region: u8, night: bool, battle: bool, rain: u8, roof: bool, ambient: bool) -> Vec<f32> {
        let c = AudioChannel::<8>::new();
        c.set_scene(region, night, roof, battle);
        if ambient {
            c.set_biome_ambience(BiomeId::Surface, 0.65);
        } else {
            c.set_music_state(1, 0.45);
        }
        c.set_rain_and_depth(rain, false);
        let mut m = AudioMixer::new(16000.0);
        let mut out = vec![0.0; 32000];
        m.render_from_channel(&c, &mut out);
        assert!(out.iter().all(|v| v.is_finite() && v.abs() < 0.45));
        assert!(out.iter().any(|v| v.abs() > 0.001));
        assert_eq!(m.sanitized_sample_count(), 0);
        out
    }
    #[test]
    fn every_trl_region_and_duel_has_a_distinct_score() {
        let mut scores = std::collections::HashSet::new();
        for region in 1..=23 {
            let samples = pcm(region, false, false, 0, false, false);
            let signature = samples
                .iter()
                .step_by(43)
                .map(|v| (v * 32767.0) as i16)
                .collect::<Vec<_>>();
            assert!(scores.insert(signature), "region {region}");
        }
        assert_ne!(
            pcm(3, false, true, 0, false, false),
            pcm(3, false, false, 0, false, false)
        );
    }
    #[test]
    fn all_regions_have_audibly_distinct_atmosphere_with_music_off() {
        let beds: Vec<_> = (1..=23)
            .map(|region| pcm(region, false, false, 0, false, true))
            .collect();
        for (i, bed) in beds.iter().enumerate() {
            for (j, other) in beds[..i].iter().enumerate() {
                let diff = bed
                    .iter()
                    .zip(other)
                    .step_by(10)
                    .map(|(a, b)| (a - b).powi(2))
                    .sum::<f32>();
                let rms = (diff / (bed.len() / 10) as f32).sqrt();
                // Distinct above the 16-bit noise floor, not just unequal floats.
                assert!(rms > 0.00025, "regions {} and {}: {rms}", i + 1, j + 1);
            }
        }
    }

    #[test]
    fn rapid_crossings_keep_the_newest_region_and_spend_no_gameplay_voices() {
        for hz in [8000.0, 48000.0] {
            let c = AudioChannel::<8>::new();
            c.set_biome_ambience(BiomeId::Surface, 1.0);
            c.set_rain_and_depth(100, false);
            let mut m = AudioMixer::new(hz);
            let mut out = [0.0; 512];
            for i in 0..350 {
                let id = if i < 170 { (i % 23 + 1) as u8 } else { 15 };
                c.set_scene(id, i % 3 == 0, i % 4 == 0, i % 5 == 0);
                m.render_from_channel(&c, &mut out);
                assert!(out.iter().all(|v| v.is_finite() && v.abs() < 0.65));
            }
            assert_eq!(m.air.accent.id, 15);
            assert_eq!(m.air.exchange, 1.0);
            assert_eq!(m.active_voice_count(), 0);
            assert_eq!(m.sanitized_sample_count(), 0);
        }
    }

    fn cue(sound: SoundId, priority: u8, world_x: f32) -> AudioCommand {
        AudioCommand::PlayVoice {
            voice_tag: 6,
            sound,
            priority,
            gain: 0.8,
            world_x,
            world_y: 0.0,
            seed: 17,
        }
    }

    #[test]
    fn only_audible_warnings_duck_and_pause_releases_the_bed() {
        let c = AudioChannel::<8>::new();
        c.set_scene(1, false, false, false);
        c.set_biome_ambience(BiomeId::Surface, 0.8);
        let mut m = AudioMixer::new(16000.0);
        let mut reference = AudioMixer::new(16000.0);
        let mut out = [0.0; 1600];
        let mut clear = [0.0; 1600];
        m.render_from_channel(&c, &mut out);
        reference.render_from_channel(&c, &mut clear);
        c.try_push_voice(cue(SoundId::Echo, 7, 0.0));
        m.render_from_channel(&c, &mut out);
        reference.render_from_channel(&c, &mut clear);
        assert!(m.warning > 0.95);
        m.apply_command(AudioCommand::StopVoice { voice_tag: 6 });
        let energy = |data: &[f32]| data.iter().map(|x| x * x).sum::<f32>();
        m.render_from_channel(&c, &mut out);
        reference.render_from_channel(&c, &mut clear);
        assert!(energy(&out) < 0.41 * energy(&clear));
        for _ in 0..20 {
            m.render_from_channel(&c, &mut out);
        }
        assert!(m.warning < 0.002);
        for alert in [SoundId::Bell, SoundId::Parry, SoundId::Hurt] {
            c.try_push_voice(cue(alert, 8, 0.0));
            m.render_from_channel(&c, &mut out);
            assert!(m.warning > 0.95);
            c.set_paused(true);
            m.render_from_channel(&c, &mut out);
            assert_eq!(m.warning, 0.0);
            c.set_paused(false);
        }
        for event in [
            cue(SoundId::Hurt, 9, 300.0),
            cue(SoundId::Echo, 5, 0.0),
            cue(SoundId::Craft, 7, 0.0),
        ] {
            c.try_push_voice(event);
            m.render_from_channel(&c, &mut out);
            assert_eq!(m.warning, 0.0);
        }
        c.set_volumes(100, 100, 100, 0, false);
        c.try_push_voice(cue(SoundId::Bell, 9, 0.0));
        m.render_from_channel(&c, &mut out);
        assert_eq!(m.warning, 0.0);
    }

    #[test]
    fn wet_surfaces_night_and_tide_are_audible_at_music_zero() {
        let day = pcm(1, false, false, 0, false, true);
        assert_ne!(day, pcm(1, true, false, 0, false, true));
        assert_ne!(day, pcm(7, false, false, 0, false, true));
        assert_ne!(day, pcm(1, false, false, 92, false, true));
        assert_ne!(
            pcm(1, false, false, 92, false, true),
            pcm(1, false, false, 92, true, true)
        );
    }
    #[test]
    fn region_exchange_is_continuous_and_respects_pause() {
        let c = AudioChannel::<8>::new();
        let mut m = AudioMixer::new(48000.0);
        c.set_scene(6, false, false, false);
        c.set_music_state(2, 0.42);
        let mut out = vec![0.0; 48000];
        m.render_from_channel(&c, &mut out);
        let tail = out[out.len() - 2];
        c.set_scene(3, false, false, false);
        m.render_from_channel(&c, &mut out);
        assert!((out[0] - tail).abs() < 0.003);
        assert!(m.score.fade > 0.5 && m.score.fade < 1.0);
        c.set_paused(true);
        m.render_from_channel(&c, &mut out);
        assert!(out.iter().all(|v| *v == 0.0));
        c.set_paused(false);
        m.render_from_channel(&c, &mut out);
        assert_eq!(m.score.fade, 1.0);
        assert_eq!(m.score.active.key & 255, 3);
        assert_eq!(m.active_voice_count(), 0);
    }
    #[test]
    fn cave_tail_cannot_leak_through_a_mute_or_session_change() {
        let c = AudioChannel::<8>::new();
        let mut m = AudioMixer::new(48000.0);
        c.set_scene(11, false, true, false);
        c.set_rain_and_depth(0, true);
        let mut out = vec![0.0; 12000];
        c.try_push_voice(AudioCommand::PlayVoice {
            voice_tag: 1,
            sound: SoundId::StoneStep,
            priority: 2,
            gain: 0.8,
            world_x: 0.0,
            world_y: 0.0,
            seed: 11,
        });
        m.render_from_channel(&c, &mut out);
        assert_eq!(m.active_voice_count(), 0);
        assert!(out[10800..].iter().any(|s| s.abs() > 0.0001));
        c.set_volumes(100, 100, 100, 0, false);
        m.render_from_channel(&c, &mut out);
        assert!(out.iter().all(|s| *s == 0.0));
        c.set_volumes(100, 100, 100, 100, false);
        c.stop_all();
        m.render_from_channel(&c, &mut out);
        assert!(out.iter().all(|s| *s == 0.0));
    }
}
