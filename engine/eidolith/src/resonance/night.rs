// SPDX-License-Identifier: Apache-2.0
//! Two fixed instrument banks exchange one score on phrase changes. The
//! callback reads a single published observation and never touches a world.
use super::{AudioChannel, BiomeId, Ordering};

const NIGHT: u32 = 1 << 8;
const ROOF: u32 = 1 << 9;
const DUEL: u32 = 1 << 10;
// 23 regions need five bits. Keep the boss and landscape in the same
// atomic publication, using bits 5..7 and 31 for the ten encounter scores.
pub(super) const REGION: u32 = 31;
fn motif(scene: u32) -> u32 {
    ((scene >> 5) & 7) | ((scene >> 28) & 8)
}
pub(super) const CLASSIC: u32 = 1 << 11;

// The Android Classic field has an authoritative biome selection already.
// Join it to the clock/cover observation once per block. Do not infer
// world geography in the mixer or change the host's Moonwake admission.
pub(super) fn resolve(scene: u32, biome: BiomeId) -> u32 {
    if scene & CLASSIC == 0 {
        return scene;
    }
    scene
        | match biome {
            BiomeId::Surface => 6, // Vitrial Steppe
            BiomeId::Lanternfen => 1,
            BiomeId::Cavern => 11,
            BiomeId::Underworld => 14,
        }
}

impl<const N: usize> AudioChannel<N> {
    pub(crate) fn set_classic_scene(&self, night: bool, sheltered: bool) {
        let word = CLASSIC | (u32::from(night) * NIGHT) | (u32::from(sheltered) * ROOF);
        self.scene.store(word, Ordering::Release);
    }

    #[cfg(test)]
    pub(crate) fn set_scene(&self, region: u8, night: bool, sheltered: bool, duel: bool) {
        self.set_landscape(region, night, sheltered, u8::from(duel), None);
    }
    pub(crate) fn set_landscape(
        &self,
        region: u8,
        night: bool,
        sheltered: bool,
        boss: u8,
        approach: Option<(u8, u8, u8)>,
    ) {
        // A missing field observation keeps the original binary cave control.
        let has_shade = u32::from(approach.is_some()) << 30;
        let approach = approach.unwrap_or_default();
        let score = u32::from(boss.min(10));
        let word = (u32::from(region) & REGION)
            | ((score & 7) << 5)
            | ((score & 8) << 28)
            | (u32::from(night) * NIGHT)
            | (u32::from(sheltered) * ROOF)
            | (u32::from(boss != 0) * DUEL)
            | (u32::from(approach.0.min(23)) << 12)
            | (u32::from(approach.1.min(48)) << 17)
            | (u32::from(approach.2.min(100)) << 23)
            | has_shade;
        self.scene.store(word, Ordering::Release);
    }
}

// Texture attached to an existing approved footfall. No timer, extra
// voice, contact extrapolation, or access to concealed terrain. Capture
// the surface on admission so crossing a border cannot retune a live hit.
#[derive(Clone, Copy, Debug)]
enum Color {
    Dry,
    Reed,
    Twig,
    Rime,
    Grit,
    Glass,
    Hollow,
    Cinder,
}
#[derive(Clone, Copy, Debug)]
pub(super) struct Contact {
    color: Color,
    wet: bool,
    phase: f32,
}
impl Contact {
    pub(super) const DRY: Self = Self {
        color: Color::Dry,
        wet: false,
        phase: 0.0,
    };
    pub(super) fn at(scene: u32, cave: bool, rain: f32) -> Self {
        let region = scene & REGION;
        let color = match region {
            0 => Color::Dry,
            12 | 23 => Color::Glass,
            15 => Color::Cinder,
            21 => Color::Reed,
            22 => Color::Grit,
            _ if cave => Color::Hollow,
            1 | 7 | 8 => Color::Reed,
            2 | 5 => Color::Grit,
            3 | 9 | 10 | 16 => Color::Twig,
            4 | 19 => Color::Rime,
            6 | 18 | 20 => Color::Glass,
            11 | 13 | 14 => Color::Hollow,
            _ => Color::Dry,
        };
        Self {
            color,
            wet: region != 0 && !cave && rain > 0.0 && scene & ROOF == 0,
            phase: 0.0,
        }
    }

    #[inline]
    pub(super) fn sample(&mut self, t: f32, noise: f32, low: f32, hz: f32) -> f32 {
        let hit = |at: f32, width: f32| (1.0 - (t - at).abs() * width).max(0.0);
        let high = noise - low;
        let body = match self.color {
            Color::Dry => 0.0,
            Color::Reed => {
                // Soft compression, then a higher release as the toe lifts.
                let toe = hit(0.40, 4.0);
                low * hit(0.13, 7.0) * 0.22 + high * toe * toe * 0.15
            }
            Color::Twig => {
                let snap = hit(0.14, 24.0) + hit(0.29, 15.0) * 0.65;
                high * snap * 0.35 + low * hit(0.32, 5.0) * 0.11
            }
            Color::Rime => high * hit(0.23, 4.5) * 0.17 - low * 0.18,
            Color::Grit => high * (hit(0.12, 8.0) + hit(0.33, 5.0)) * 0.13,
            Color::Glass => {
                // A thin shard rings behind the heel. One continuous phase
                // across blocks, with a short attack to avoid a hard edge.
                let tick = wave(&mut self.phase, hz * 847.0);
                tick * (t * 30.0).min(1.0) * 0.085
            }
            Color::Hollow => low * hit(0.21, 4.5) * 0.24 - high * 0.08,
            Color::Cinder => high * (hit(0.08, 22.0) + hit(0.36, 38.0)) * 0.31,
        };
        if self.wet {
            // Rain leaves a short spray after the first impact. Keep the
            // regional texture audible underneath even in a downpour.
            body + noise * hit(0.23, 6.0) * 0.13
        } else {
            body
        }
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
    phase: [f32; 10],
    string_step: [f32; 2],
    string_level: [f32; 2],
    string_decay: f32,
    strike: usize,
    pulse_depth: f32,
    mallet: f32,
    meter: f32,
    index: usize,
    root: f32,
    melody: f32,
    chord: f32,
    rests: u16,
    shape: usize,
    cycle: usize,
    answer: f32,
    level: f32,
    target: f32,
    slew: f32,
    clock: u32,
    tempo: u32,
    minute: u32,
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
            // Root ratio, subdivision rate, rest pattern and instrument.
            // The home key stays audible beneath each encounter.
            let (shift, speed, gaps, voice) = match (key >> 11) & 15 {
                1 => (0.75, 212, 0x2244, 1),  // Fen Crown, paired calls
                2 => (0.5, 198, 0x5454, 2),   // Bell Eater, tolls
                3 => (1.25, 226, 0x4888, 0),  // Pearl Widow
                4 => (1.5, 264, 0x0812, 5),   // Storm Kite
                5 => (0.5, 242, 0x4040, 4),   // Kiln Heart
                6 => (0.625, 204, 0x4924, 3), // Tide Father
                7 => (0.75, 196, 0x5144, 0),  // Hollow Choir
                8 => (1.0, 232, 0x1248, 1),   // Honey Saint
                9 => (1.125, 252, 0x4210, 2), // Star Warden
                _ => (0.75, 236, 0x2024, 4),  // Cinder Oracle
            };
            root *= shift;
            tempo = speed;
            rests = gaps;
            shape = voice;
        } else if track == 3 || track == 4 {
            root *= 0.75;
            tempo = tempo * 4 / 5;
            rests |= 0x2288;
        }
        let mut p = Self {
            key,
            root: root / rate,
            // Integer sample clock. All supported device rates are integral.
            // Retain the fraction past every beat, including the final bar.
            tempo: u32::from(tempo),
            minute: (60.0 * rate).round() as u32,
            cycle: if tempo < 96 {
                7
            } else if tempo < 100 {
                8
            } else if tempo > 192 {
                12
            } else {
                9
            },
            // Opposite banks of a resonating soundboard. No delay buffer or
            // gameplay voice. Release lengths are independent of device rate.
            string_decay: 1.0 - [3.0, 5.1, 2.1, 2.5, 4.4, 3.4][shape] / rate,
            level: 1.0,
            target: 1.0,
            slew: 1.0 / (rate * 0.23),
            rests,
            shape,
            ..Self::default()
        };
        p.tune();
        p
    }
    fn tune(&mut self) {
        // Each line is eight bars. Chords move beneath a regional figure,
        // interrupted by a high answer and a bar of air before the reprise.
        const CHANGES: [[u8; 8]; 9] = [
            [0, 0, 2, 3, 0, 1, 2, 3],
            [0, 1, 4, 2, 1, 2, 5, 3],
            [2, 3, 0, 4, 2, 1, 5, 3],
            [4, 1, 2, 2, 4, 1, 3, 5],
            [0, 2, 1, 3, 4, 2, 3, 3],
            [1, 4, 2, 0, 5, 4, 1, 2],
            [4, 2, 5, 3, 1, 2, 5, 3],
            [0, 1, 4, 0, 2, 3, 5, 3],
            [0, 0, 2, 3, 0, 1, 3, 0],
        ];
        const BASS: [f32; 6] = [1., 1.2, 0.8, 0.75, 0.9, 2. / 3.];
        // E B D F# relative to D. Silence occupies the omitted beats.
        const THEME: [f32; 8] = [1.125, 0., 0.841, 1., 0., 1.26, 0., 0.];
        let section = self.index / 64;
        let phrase = if section + 1 == self.cycle {
            8
        } else {
            section % 8
        };
        let bar = (self.index / 8) % 8;
        let beat = self.index % 8;
        let region = (self.key & 255) as usize;
        let tone = CHANGES[phrase][bar] as usize;
        self.chord = self.root * BASS[tone];
        let figure = if phrase == 2 || phrase == 6 {
            (self.shape + region % 5 + 1) % 6
        } else {
            self.shape
        };
        let reverse = (bar % 4 == 3) ^ matches!(phrase, 3 | 6);
        let degree = NOTES[figure][if reverse { 7 - beat } else { beat }];
        let high = bar % 4 == 2 && !matches!(phrase, 3 | 5);
        let quiet = phrase == 4 && bar >= 5 || phrase == 8 && bar == 7;
        self.target = if quiet {
            0.
        } else if phrase == 3 {
            0.62
        } else {
            1.
        };
        self.melody = if matches!(phrase, 1 | 8) && bar == 0 {
            self.root * 2. * THEME[beat]
        } else if self.rests.rotate_left((phrase * 2) as u32) & (1 << (self.index % 16)) != 0
            || phrase == 3 && beat % 2 == 1
            || quiet
        {
            0.0
        } else {
            self.chord * SCALE[degree] * if high { 3.0 } else { 2.0 }
        };
        // Plucked accompaniment and a brushed downbeat. Low desert strings
        // accent 3+3+2, the coasts rock between two voicings, glass answers
        // on the offbeat. Leave the three bars of air completely exposed.
        let stroke = match region {
            5 | 13 | 15 | 22 => 0b01001001,
            7 | 8 | 14 | 21 => 0b00010001,
            4 | 6 | 12 | 20 | 23 => 0b10010010,
            2 | 9 | 10 | 17 => 0b10100101,
            _ => 0b00100101,
        };
        self.strike = 2;
        if !quiet && stroke & (1 << beat) != 0 {
            let voice = usize::from((3..6).contains(&beat));
            self.strike = voice;
            let strings = match self.shape {
                0 | 2 => [1.5, 2.25, 2.4, 3.0],
                1 | 4 => [1.0, 1.5, 2.0, 2.4],
                _ => [2.0, 2.4, 3.0, 3.6],
            };
            let degree = if beat == 0 {
                0
            } else {
                (bar + beat + phrase + region) % 4
            };
            self.string_step[voice] = self.chord * strings[degree];
            self.pulse_depth = if phrase == 0 || phrase == 8 {
                0.0
            } else if self.key & DUEL != 0 {
                0.052
            } else if matches!(region, 2 | 5 | 9 | 13 | 15 | 17 | 19 | 22) {
                0.040
            } else {
                0.014
            };
            self.mallet = if phrase == 3 {
                0.019
            } else if beat == 0 {
                0.041
            } else {
                0.033
            };
        } else {
            self.pulse_depth = 0.;
        }
        // A lower countermelody in the second half, voiced once per note.
        self.answer = if self.key & DUEL == 0
            && matches!(phrase, 2 | 5 | 6 | 7)
            && (beat + region) % 3 == 0
        {
            self.chord * SCALE[NOTES[(self.shape + 2) % 6][7 - beat]]
        } else {
            0.0
        };
    }
    #[inline]
    fn sample(&mut self) -> (f32, f32) {
        if self.minute == 0 {
            return (0.0, 0.0);
        }
        self.clock += self.tempo;
        if self.clock >= self.minute {
            self.clock -= self.minute;
            self.index += 1;
            if self.index == 64 * self.cycle {
                self.index = 0;
            }
            self.tune();
        }
        self.meter = self.clock as f32 / self.minute as f32;
        self.level += (self.target - self.level).clamp(-self.slew, self.slew);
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
        let reply = if self.answer > 0.0 {
            wave(&mut self.phase[5], self.answer) * t * (1.0 - t) * 0.11
        } else {
            0.0
        };
        // Keep the phase when re-plucking a ringing string. The upper
        // partial fades before the body and the second string leans right.
        let mut strings = [0.0; 2];
        for (i, sound) in strings.iter_mut().enumerate() {
            let level = &mut self.string_level[i];
            if self.strike == i && t < 0.035 {
                *level += (self.mallet - *level) * (880.0 * 60.0 / self.minute as f32);
            } else {
                *level *= self.string_decay;
            }
            if *level < 0.000001 {
                *level = 0.;
                continue;
            }
            let tone = wave(&mut self.phase[6 + 2 * i], self.string_step[i]);
            let color = if matches!(self.shape, 3 | 5) {
                2.743
            } else if self.shape == 2 {
                1.006
            } else {
                2.008
            };
            let overtone = wave(&mut self.phase[7 + 2 * i], self.string_step[i] * color);
            *sound = *level * (tone + overtone * (*level * 13.0));
        }
        let brush = envelope * envelope * self.pulse_depth;
        let bed = bass * (0.024 + brush) + root * 0.013 + pulse;
        (
            (bed + fifth * 0.015 + note * 0.083 + reply * 0.52 + strings[0] + strings[1] * 0.48)
                * self.level,
            (bed + fifth * 0.020 + note * 0.064 + reply + strings[1] + strings[0] * 0.48)
                * self.level,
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
        // Part::start has two arrangements for a region and one per boss.
        // The Classic stripe may change the host cue (1↔2) under a steady
        // continental sky. Keep both banks and the in-flight phrase intact.
        let arrangement = match (scene & REGION, scene & DUEL, track) {
            _ if scene & CLASSIC != 0 => track,
            (0, _, _) => track,
            (_, 0, 3 | 4) => 3,
            _ => 1,
        };
        let key = scene & (REGION | DUEL) | (motif(scene) << 11) | (u32::from(arrangement) << 16);
        if key == self.active.key {
            return;
        }
        // A retreat during a crossfade reverses the same two oscillators.
        // Complementing the envelope preserves the instantaneous weights.
        if key == self.old.key && self.fade < 1.0 {
            std::mem::swap(&mut self.active, &mut self.old);
            self.fade = 1.0 - self.fade;
            return;
        }
        // A third destination waits until the current pair settles.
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
    depth: f32,
    resonance: f32,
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
        let id = scene & REGION;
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
        // These upper bits never enter the score or gesture key. Surf and
        // foliage arrive from the next stretch before the theme hands over.
        let other = (scene >> 12) & 31;
        let mix = ((scene >> 17) & 63) as f32 * 0.01;
        let blend = |state: &mut f32, a: bool, b: bool| {
            let target = if a { 1. - mix } else { 0. } + if b { mix } else { 0. };
            *state += (target - *state) * slow;
        };
        blend(&mut self.sea, matches!(id, 7 | 8), matches!(other, 7 | 8));
        blend(
            &mut self.leaves,
            matches!(id, 1..=3 | 9 | 10 | 16),
            matches!(other, 1..=3 | 9 | 10 | 16),
        );
        blend(
            &mut self.stream,
            matches!(id, 1 | 21),
            matches!(other, 1 | 21),
        );
        smooth(&mut self.cover, scene & ROOF != 0);
        let depth = if scene & (1 << 30) == 0 {
            f32::from(u8::from(cave))
        } else {
            ((scene >> 23) & 127) as f32 * 0.01
        };
        self.depth += (depth - self.depth) * slow;
        smooth(&mut self.night, scene & NIGHT != 0);
        let gust = wave(&mut self.gust, hz * 0.073) * 0.5 + 0.5;
        let swell = wave(&mut self.surf, hz * 0.157) * 0.5 + 0.5;
        self.wind += (noise - self.wind) * 0.054;
        self.breeze += (noise - self.breeze) * 0.23;
        let rustle = self.breeze - self.wind;
        let outside = 1.0 - self.cover * 0.85;
        let open = outside + (0.04 - outside) * self.depth;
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
        // Retain a faint third harmonic above the low air column on small
        // speakers. Crossfade both ways, including a retreat at a cave lip.
        let tunnel = if self.depth > 0.0001 {
            let step = hz * (49.0 + 1.35 * gust + id as f32 * 0.57);
            let air = wave(&mut self.hollow, step);
            let overtone = wave(&mut self.resonance, step * (3.01 + 0.019 * swell));
            self.drip += hz * (0.21 + 0.19 * swell);
            if self.drip >= 1.0 {
                self.drip -= 1.0;
            }
            let peak = (1.0 - self.drip * 12.0).max(0.0);
            let ring = wave(&mut self.drip_pitch, hz * (750.0 + 130.0 * peak));
            let body = (air * 0.026 + overtone * 0.012) * (0.55 + 0.45 * swell);
            let drop = ring * peak * peak * (self.drip * 600.0).min(1.0) * 0.048;
            self.depth * (body + drop)
        } else {
            0.0
        };
        // Two fixed voices even if the player oscillates across a boundary.
        // Preserve the gesture across day, weather and battle changes.
        if self.accent.id != id && self.tail.id == id && id != 0 && self.exchange < 1.0 {
            std::mem::swap(&mut self.accent, &mut self.tail);
            self.exchange = 1.0 - self.exchange;
        }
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
    mix: f32,
    slew: f32,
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
            mix: 0.0,
            slew: 24.0 / rate,
        }
    }
    pub(super) fn audible(&self) -> bool {
        self.mix > 0.0001
    }
    pub(super) fn clear(&mut self) {
        self.used = 0;
        self.feedback = 0.0;
        self.mix = 0.0;
    }
    #[inline]
    pub(super) fn process(&mut self, left: f32, right: f32, cave: bool) -> (f32, f32) {
        self.mix += (f32::from(u8::from(cave)) - self.mix) * self.slew;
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
        // On exit, release the old reflections without sending new
        // above-ground footsteps into the abandoned chamber.
        let send = if cave { (left + right) * 0.5 } else { 0.0 };
        self.delay[self.index] = (send + self.feedback).clamp(-1.0, 1.0);
        self.index = (self.index + 1) & 4095;
        self.used = (self.used + 1).min(4096);
        (
            (a * 0.21 + b * 0.09) * self.mix,
            (b * 0.22 + a * 0.08) * self.mix,
        )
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
    // The soundtrack exporter requests one complete performance. A normal
    // test run checks the first 4096 frames without opening a file.
    #[test]
    fn record_one_regional_form() {
        use std::io::Write;
        let request = std::env::var_os("VESPER_MUSIC_RECORD");
        let region = if request.is_some() {
            std::env::var("VESPER_MUSIC_STEM")
                .unwrap()
                .parse::<u8>()
                .unwrap()
        } else {
            3
        };
        assert!((1..=23).contains(&region));
        let c = AudioChannel::<8>::new();
        c.set_scene(region, false, false, false);
        c.set_music_state(1, 0.86);
        let underground = matches!(region,9..=15|21..=23);
        c.set_biome_ambience(
            if underground {
                BiomeId::Cavern
            } else {
                BiomeId::Surface
            },
            0.13,
        );
        c.set_rain_and_depth(
            if matches!(region, 1 | 3 | 8 | 19) {
                36
            } else {
                0
            },
            underground,
        );
        let mut m = AudioMixer::new(48000.0);
        let part = Part::start(u32::from(region) | (1 << 16), 48000.);
        let frames =
            (60. * 48000. * part.cycle as f64 * 64. / f64::from(part.tempo)).round() as usize;
        let mut remaining = if request.is_some() { frames } else { 4096 };
        let mut output = request.map(|p| {
            std::fs::OpenOptions::new()
                .write(true)
                .create_new(true)
                .open(p)
                .unwrap()
        });
        let mut buffer = [0.0f32; 4096];
        let mut bytes = [0u8; 16384];
        let mut peak = 0.0f32;
        while remaining > 0 {
            let count = remaining.min(buffer.len() / 2);
            let slice = &mut buffer[..count * 2];
            m.render_from_channel(&c, slice);
            for (sample, dst) in slice.iter().zip(bytes.chunks_exact_mut(4)) {
                assert!(sample.is_finite());
                peak = peak.max(sample.abs());
                dst.copy_from_slice(&sample.to_le_bytes());
            }
            if let Some(f) = &mut output {
                f.write_all(&bytes[..count * 8]).unwrap();
            }
            remaining -= count;
        }
        assert!(peak > 0.0001 && peak < 0.30);
        assert_eq!(m.sanitized_sample_count(), 0);
    }

    #[test]
    fn regional_forms_keep_time_through_the_final_bar() {
        for region in 1..=23 {
            for track in [1, 3] {
                let mut part = Part::start(region | (track << 16), 48000.);
                let seconds = part.cycle as f64 * 64. * 60. / f64::from(part.tempo);
                assert!((180.0..=360.0).contains(&seconds), "{region} {seconds}");
                let mut answers = 0;
                let mut air = 0;
                for i in 0..part.cycle * 64 {
                    part.index = i;
                    part.tune();
                    if part.answer > 0.0 {
                        answers += 1;
                    }
                    if part.target == 0.0 {
                        air += 1;
                    }
                    assert!(part.chord.is_finite() && part.melody.is_finite());
                }
                assert!(answers > 0 && air >= 16);
                part.clock = part.minute - 1;
                part.sample();
                assert_eq!(part.index, 0);
                assert_eq!(part.clock, part.tempo - 1);
            }
        }
    }
    #[test]
    fn ten_battle_scores_keep_the_home_biome_and_weather() {
        let channel = AudioChannel::<8>::new();
        let mut scores = std::collections::BTreeSet::new();
        for boss in 1..=10 {
            channel.set_landscape(23, true, true, boss, Some((17, 43, 98)));
            let scene = channel.scene.load(Ordering::Acquire);
            assert_eq!(scene & REGION, 23);
            assert_eq!(scene & (NIGHT | ROOF | DUEL | CLASSIC), NIGHT | ROOF | DUEL);
            assert_eq!(scene >> 12 & 31, 17);
            assert_eq!(scene >> 17 & 63, 43);
            assert_eq!(scene >> 23 & 127, 98);
            let mut score = Score::default();
            score.prepare(scene, 1, 48000.);
            let mut hash = 0u64;
            for _ in 0..48000 {
                let (l, r) = score.sample();
                assert!(l.is_finite() && r.is_finite());
                hash = hash.rotate_left(5) ^ u64::from((l + r).to_bits());
            }
            assert!(scores.insert(hash));
        }
    }
    #[test]
    fn shore_sounds_before_the_music_changes() {
        let c = AudioChannel::<8>::new();
        let mut air = Air::default();
        let mut music = Score::default();
        for (next, weight) in [(0, 0), (7, 30), (7, 48), (0, 0)] {
            c.set_landscape(5, false, false, 0, Some((next, weight, 0)));
            let scene = c.scene.load(Ordering::Acquire);
            music.prepare(scene, 1, 48000.);
            for _ in 0..48000 {
                air.sample(scene, 1. / 48000., 0.2, 0., false);
            }
            assert!((air.sea - f32::from(weight) * 0.01).abs() < 0.02);
            assert_eq!(music.active.key, 5 | (1 << 16));
            assert_eq!(music.old.key, 0);
            assert_eq!(air.accent.id, 5);
        }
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

    fn contact(region: u8, sound: SoundId, rain: u8, shelter: bool, block: usize) -> Vec<f32> {
        let channel = AudioChannel::<8>::new();
        let mut mixer = AudioMixer::new(48_000.0);
        channel.set_scene(region, false, shelter, false);
        channel.set_rain_and_depth(rain, false);
        channel.set_volumes(100, 0, 0, 100, false);
        assert!(channel.try_push_voice(cue(sound, 3, -1.0)));
        let mut pcm = vec![0.0; 11_520];
        for (i, samples) in pcm.chunks_mut(block * 2).enumerate() {
            if i == 1 {
                // The accepted strike keeps its identity across a crossing.
                channel.set_scene(15, true, true, false);
            }
            mixer.render_from_channel(&channel, samples);
        }
        assert_eq!(mixer.active_voice_count(), 0);
        assert!(pcm.iter().all(|v| v.is_finite() && v.abs() <= 1.0));
        pcm
    }

    #[test]
    fn regional_footfalls_preserve_material_pan_and_contact_across_blocks() {
        let mut unique = std::collections::HashSet::new();
        let mut min_rms = 1.0_f32;
        for cue in [
            SoundId::EarthStep,
            SoundId::MossStep,
            SoundId::StoneStep,
            SoundId::Landing,
        ] {
            let dry = contact(17, cue, 0, false, 192);
            for id in [1, 3, 4, 5, 6, 11, 15] {
                let hit = contact(id, cue, 0, false, 192);
                assert_eq!(hit, contact(id, cue, 0, false, 5760));
                let signature = hit
                    .iter()
                    .step_by(13)
                    .map(|s| (s * 32767.0) as i16)
                    .collect::<Vec<_>>();
                assert!(unique.insert(signature));
                let energy = |side| hit.iter().skip(side).step_by(2).map(|s| s * s).sum::<f32>();
                assert!(energy(0) > energy(1));
                let delta = hit
                    .iter()
                    .zip(&dry)
                    .map(|(a, b)| (a - b).powi(2))
                    .sum::<f32>();
                min_rms = min_rms.min((delta / hit.len() as f32).sqrt());
            }
            let rain = contact(6, cue, 85, false, 192);
            assert_ne!(rain, contact(1, cue, 85, false, 192));
            assert_ne!(rain, contact(6, cue, 0, false, 192));
            assert_eq!(
                contact(6, cue, 85, true, 192),
                contact(6, cue, 0, true, 192)
            );
        }
        println!(
            "{} dry contact signatures, smallest RMS change {min_rms:.6}",
            unique.len()
        );
        assert!(min_rms > 0.001);
        // Ambiguous contact and UI cues must not infer a surface.
        for cue in [SoundId::Footstep, SoundId::UiClick] {
            assert_eq!(
                contact(1, cue, 0, false, 192),
                contact(6, cue, 85, false, 192)
            );
        }
    }

    #[test]
    fn crossing_a_cave_lip_releases_the_air_and_reflections_even_with_music_off() {
        let channel = AudioChannel::<8>::new();
        channel.set_scene(3, false, false, false);
        channel.set_biome_ambience(BiomeId::Surface, 0.5);
        let mut mixer = AudioMixer::new(48_000.0);
        let mut pcm = [0.0; 384];
        let mut reference = AudioMixer::new(48_000.0);
        let mut outside = pcm;
        for _ in 0..100 {
            reference.render_from_channel(&channel, &mut outside);
            mixer.render_from_channel(&channel, &mut pcm);
        }
        reference.render_from_channel(&channel, &mut outside);
        channel.set_rain_and_depth(0, true);
        mixer.render_from_channel(&channel, &mut pcm);
        // Compare against exactly the same noise block without a transition.
        assert!((pcm[0] - outside[0]).abs() < 0.00001);
        assert!(mixer.air.depth > 0.0 && mixer.air.depth < 0.02);
        for _ in 0..400 {
            mixer.render_from_channel(&channel, &mut pcm);
        }
        assert!(mixer.air.depth > 0.99 && mixer.room.audible());
        channel.set_rain_and_depth(0, false);
        mixer.render_from_channel(&channel, &mut pcm);
        assert!(mixer.air.depth > 0.97 && mixer.room.audible());
        for _ in 0..400 {
            mixer.render_from_channel(&channel, &mut pcm);
        }
        assert!(mixer.air.depth < 0.01 && !mixer.room.audible());
        assert_eq!(mixer.active_voice_count(), 0);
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
    fn equivalent_local_cues_cannot_restart_a_regional_phrase() {
        let mut fixed = Score::default();
        let mut crossed = Score::default();
        let c = AudioChannel::<8>::new();
        for (id, boss, cue) in [(5, 0, 1), (3, 0, 1), (5, 0, 1), (5, 0, 3), (5, 6, 1)] {
            for block in 0..256 {
                c.set_landscape(id, false, false, boss, Some((8, block as u8 % 49, 0)));
                let scene = c.scene.load(Ordering::Acquire);
                fixed.prepare(scene, cue, 48000.);
                let stripe = if boss != 0 {
                    block as u8 % 4 + 1
                } else {
                    block as u8 % 2 + cue
                };
                crossed.prepare(scene, stripe, 48000.);
                for _ in 0..192 {
                    assert_eq!(fixed.sample(), crossed.sample());
                }
            }
            assert_eq!(crossed.active.key & REGION, u32::from(id));
            assert_eq!(crossed.fade, 1.0);
        }
        c.set_classic_scene(false, false);
        let classic = resolve(c.scene.load(Ordering::Acquire), BiomeId::Surface);
        crossed.prepare(classic, 2, 48000.);
        assert_eq!(crossed.active.key >> 16, 2);
    }

    #[test]
    fn stepping_back_across_the_ridge_keeps_the_phrase() {
        let mut s = Score::default();
        s.prepare(3, 1, 48000.0);
        for _ in 0..6021 {
            s.sample();
        }
        for _ in 0..24 {
            s.prepare(6, 2, 48000.0);
            for _ in 0..96 {
                s.sample();
            }
            let phase = s.old.phase;
            let weight = 1.0 - s.fade;
            s.prepare(3, 1, 48000.0);
            assert_eq!(s.active.phase, phase);
            assert_eq!(s.fade, weight);
            for _ in 0..12 {
                s.sample();
            }
        }
        assert_eq!(s.active.key & 255, 3);
        assert!(s.active.meter > 0.0);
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
