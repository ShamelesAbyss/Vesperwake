// SPDX-License-Identifier: Apache-2.0
//! Bounded game-lane observations. Never serialized or fed into simulation.
use crate::{
    synapse::{FlightRecord, FlightRecorder},
    vesper_world::VesperWorld,
};
use std::time::Instant;

const CAP: usize = 32;
const TAG: i32 = 0x53594e31; // SYN1
pub(crate) const PAGE: i32 = 105;

pub(crate) struct FieldRecorder {
    pub(crate) director: Option<Box<crate::aion_host::Director>>,
    pub(crate) encode_us: std::sync::atomic::AtomicI32,
    pub(crate) decode_us: i32,
    samples: FlightRecorder,
    peak_us: u32,
    alarmed: u32,
}

impl Default for FieldRecorder {
    fn default() -> Self {
        Self {
            director: None,
            encode_us: std::sync::atomic::AtomicI32::new(-1),
            decode_us: -1,
            samples: FlightRecorder::new(CAP),
            peak_us: 0,
            alarmed: 0,
        }
    }
}

impl FieldRecorder {
    pub(crate) fn start(&self, world: &VesperWorld) -> Option<Instant> {
        if world.continental_key().is_none()
            || (!self.samples.is_empty() && world.clock_ticks % 30 != 0)
        {
            return None;
        }
        Some(Instant::now())
    }

    pub(crate) fn finish(&mut self, world: &VesperWorld, start: Instant) {
        let sim_us = start.elapsed().as_micros().min(i32::MAX as u128) as u32;
        let (entities, alarmed, state_hash) = world.wild.local_reading(world.clock_ticks);
        if let Some(d) = self.director.as_mut() {
            d.sample(world.clock_ticks as u64, state_hash, sim_us);
        }
        self.alarmed = alarmed;
        self.peak_us = self.peak_us.max(sim_us);
        self.samples.record(FlightRecord {
            tick: world.clock_ticks as u64,
            state_hash,
            entities,
            sim_us,
        });
    }

    pub(crate) fn page(&self, world: &VesperWorld) -> [i32; 28] {
        let mut out = [0; 28];
        let Some(latest) = self.samples.latest() else {
            return out;
        };
        if world.continental_key().is_none() {
            return out;
        }
        let x = world.x.floor() as i32;
        let y = (world.y + 0.72).round() as i32;
        let (eligible, growing) = world.pasture_reading().unwrap_or((-1, -1));
        out[..14].copy_from_slice(&[
            TAG,
            self.samples.len() as i32,
            latest.entities as i32,
            self.alarmed as i32,
            world.weather_is_rain(x) as i32,
            world.is_sheltered_at(x, y - 1) as i32,
            latest.sim_us as i32,
            self.peak_us as i32,
            world
                .clock_ticks
                .saturating_sub(latest.tick as i64)
                .clamp(0, i64::from(i32::MAX)) as i32,
            eligible,
            growing,
            self.samples.tracked_bytes() as i32,
            latest.state_hash as i32,
            (latest.state_hash >> 32) as i32,
        ]);
        out[14..19].copy_from_slice(&world.strip_counts());
        out[19..28].copy_from_slice(&world.grazing_reading());
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{
        genesis::Size,
        runtime::{EidolithRuntime, EngineConfig},
        worldforge::{watershed::ForgeConfig, WorldKey},
    };

    #[test]
    fn observations_preserve_inputs_saves_and_isolate_sessions() {
        let key = WorldKey {
            seed: 142,
            id: [9; 16],
            size: Size::Tiny,
        };
        let mut control = VesperWorld::begin_forged(key, 1, ForgeConfig([0; 24])).unwrap();
        let mut rt = EidolithRuntime::new(EngineConfig::default()).unwrap();
        rt.vesper_decode(&control.encode_save()).unwrap();
        assert_eq!(rt.presentation_page(PAGE), [0; 28]);
        let mut peak = 0;
        let mut evaluated = false;
        for tick in 0..1140 {
            let jump = tick % 80 == 0;
            let axis = if tick < 570 { 0.8 } else { -0.8 };
            control.step_tick(axis, jump);
            rt.vesper_step_tick(axis, jump);
            let p = rt.presentation_page(PAGE);
            assert_eq!(p[0], TAG);
            assert_eq!(p[1], (tick / 30 + 1).min(32));
            assert!((0..=14).contains(&p[2]) && (0..=p[2]).contains(&p[3]));
            assert!(p[7] >= peak && p[7] >= p[6] && p[6] >= 0);
            assert!(p[11] <= 1024 && p[11] > 0);
            assert_eq!(p[8], tick % 30);
            assert_eq!(p[14..19], control.strip_counts());
            assert_eq!(p[19..28], control.grazing_reading());
            if let Some((sites, fresh)) = control.pasture_reading() {
                assert_eq!(p[9..11], [sites, fresh]);
            } else {
                assert_eq!(p[9..11], [-1, -1]);
            }
            assert_eq!(rt.presentation_page(PAGE), p);
            evaluated |= p[19] > 0;
            peak = p[7];
        }
        assert!(evaluated);
        assert_eq!(control.encode_save(), rt.vesper_encode());
        let save = rt.vesper_encode();
        rt.vesper_decode(&save).unwrap();
        assert_eq!(rt.presentation_page(PAGE), [0; 28]);
        rt.vesper_step_tick(0., false);
        assert_eq!(rt.presentation_page(PAGE)[1], 1);
        rt.vesper_begin(142);
        rt.vesper_step_tick(0., false);
        assert_eq!(rt.presentation_page(PAGE), [0; 28]);
    }
}
