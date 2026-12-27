// SPDX-License-Identifier: Apache-2.0
//! AION's world-lane resource controller. It has no map, entity store, RNG
//! for gameplay, or save sidecar. All times are observations, never tick input.
use crate::{
    aegis_governor::{AegisGovernor, AegisProfile, HostHardwareLimits, HostTelemetryInput},
    nexus::{NexusEngine, NexusLifecycleState, NexusSettingsV1},
    oracle::{OracleProfiler, OracleTickRecord, SubsystemTimingsUs},
    velocity::ThermalState,
    vesper_world::VesperWorld,
};
use std::time::Instant;

pub const AION: i32 = 0x41494f31;
const SAMPLE: u32 = 1 << 28;
const RESIZE: u32 = 1 << 30;
// Optional preceding frame observation, consumed by exactly one sample.
// 10 + 10 cost bits at 64 us, 7 battery bits, two charging state bits.
const COST: u32 = 1 << 29;
#[derive(Default)]
struct RenderCost {
    cpu: Option<u64>,
    gpu: Option<u64>,
    charge: Option<u8>,
    battery: Option<bool>,
}
impl RenderCost {
    fn decode(word: u32) -> Option<Self> {
        if word >> 29 != 1 {
            return None;
        }
        let read = |v| match v & 1023u32 {
            0 => None,
            n => Some(u64::from(n) * 64),
        };
        let charge = match (word >> 20) & 127 {
            127 => None,
            n @ 0..=100 => Some(n as u8),
            _ => return None,
        };
        let battery = match (word >> 27) & 3 {
            0 => None,
            1 => Some(false),
            2 => Some(true),
            _ => return None,
        };
        Some(Self {
            cpu: read(word),
            gpu: read(word >> 10),
            charge,
            battery,
        })
    }
}
const RING: usize = 64;

pub(crate) struct Director {
    engine: NexusEngine,
    governor: AegisGovernor,
    recorder: OracleProfiler,
    cost: RenderCost,
    epoch: Instant,
    size: (u32, u32),
    hz: u32,
}

impl Director {
    fn open(seed: i64, profile: AegisProfile, hz: u32) -> Option<Self> {
        // NEXUS governs the local resident window. The existing executor
        // owns its two terrain workers separately. Never create another pool.
        let settings = NexusSettingsV1 {
            worker_count: 1,
            world_width: 128,
            world_height: 128,
            max_resident_regions: 128,
            aegis_profile: profile as u8,
            ..NexusSettingsV1::full_simulation(seed as u64)
        };
        let mut engine = NexusEngine::initialize(settings).ok()?;
        engine.start().ok()?;
        let host = HostHardwareLimits {
            logical_cpus: 1,
            os_memory_budget_bytes: settings.max_memory_bytes,
            default_display_hz: hz,
            default_width: 1,
            default_height: 1,
        };
        Some(Self {
            engine,
            governor: AegisGovernor::new(profile, host),
            recorder: OracleProfiler::new(true, RING, 1).ok()?,
            cost: RenderCost::default(),
            epoch: Instant::now(),
            size: (1, 1),
            hz,
        })
    }

    pub(crate) fn sample(&mut self, tick: u64, hash: u64, elapsed: u32) {
        if self.engine.lifecycle() != NexusLifecycleState::Running
            || self.engine.advance_tick(hash).is_err()
        {
            return;
        }
        let Some(d) = self.governor.last_decision() else {
            return;
        };
        // One measurement shared with SYNAPSE. Never pass a callback
        // interval or CPU duration to the GPU/presentation metrics.
        self.recorder.record_tick(OracleTickRecord {
            tick,
            state_hash: hash,
            timings: SubsystemTimingsUs {
                total_tick_us: elapsed as u64,
                ..Default::default()
            },
            aegis_profile_u8: d.profile as u8,
            aegis_reason_u8: d.reason as u8,
            ..Default::default()
        });
    }

    fn update(&mut self, profile: AegisProfile, hz: u32, heat: u32, pressure: u32) {
        let now = self.epoch.elapsed().as_micros() as u64;
        if self.engine.lifecycle() == NexusLifecycleState::Paused {
            if self.engine.resume().is_err() {
                return;
            }
            self.governor.on_resume(now);
        }
        if hz != self.hz {
            self.hz = hz;
            self.governor
                .on_display_resize(self.size.0, self.size.1, hz);
        }
        self.governor.set_profile(profile);
        let cost = std::mem::take(&mut self.cost);
        self.governor.evaluate(
            now,
            Some(HostTelemetryInput {
                timestamp_us: now,
                display_hz: Some(hz),
                thermal: match heat {
                    0 => Some(ThermalState::Nominal),
                    1 => Some(ThermalState::Light),
                    2 => Some(ThermalState::Moderate),
                    3 => Some(ThermalState::Severe),
                    4..=6 => Some(ThermalState::Critical),
                    _ => None,
                },
                memory_pressure_permille: (pressure <= 100).then_some((pressure * 10) as u16),
                cpu_time_us: cost.cpu,
                gpu_time_us: cost.gpu,
                battery_pct: cost.charge,
                on_battery: cost.battery,
                display_size: Some(self.size),
            }),
            0,
            0,
        );
    }

    fn report(&mut self, detailed: bool) -> [i32; 28] {
        let mut v = [0; 28];
        let Some(d) = self.governor.last_decision() else {
            return v;
        };
        v[..12].copy_from_slice(&[
            AION,
            self.engine.active_capabilities().bits() as i32,
            d.profile as i32,
            d.pressure_level as i32,
            d.reason as i32,
            d.prefetch_rings as i32,
            d.lumen_tier as i32,
            d.allow_post_fx as i32,
            d.max_particles as i32,
            self.size.0 as i32,
            self.size.1 as i32,
            self.hz as i32,
        ]);
        // Landscapes are discretionary work. Keep the SDK's original LUMEN
        // decision intact, but retire premium vistas under lighter pressure.
        let cap = match d.pressure_level {
            0 => 4,
            1 => 2,
            2 => 1,
            _ => 0,
        };
        v[25] = if d.lumen_tier == 3 && d.profile as u8 == 3 {
            4
        } else {
            i32::from(d.lumen_tier)
        }
        .min(cap);
        if detailed {
            let s = self.recorder.summarize();
            v[12..19].copy_from_slice(&[
                s.samples as i32,
                s.p50_tick_us as i32,
                s.p95_tick_us as i32,
                s.worst_tick_us as i32,
                self.governor.transition_count().min(i32::MAX as u64) as i32,
                s.observed_gpu_samples as i32,
                s.observed_present_fps_samples as i32,
            ]);
        }
        v
    }
}

impl Drop for Director {
    fn drop(&mut self) {
        if self.engine.check_thread_affinity().is_ok() {
            let _ = self.engine.cancel_work();
            let _ = self.engine.shutdown();
        }
    }
}

/// AIO1 uses the existing checked 28-word bridge with a dedicated rune.
/// Zero suspends speculation, one summarizes, bit 30 reports physical
/// dimensions, bit 28 submits a host sample. Unknown encodings fail closed.
pub(crate) fn observe(
    state: &mut Option<Box<Director>>,
    world: &VesperWorld,
    input: u32,
) -> [i32; 28] {
    let empty = [0; 28];
    let sample = input & !0x000f_ffff == SAMPLE;
    let profile = AegisProfile::from_u8((input & 3) as u8).unwrap_or(AegisProfile::Balanced);
    let hz = (input >> 12) & 255;
    let pressure = (input >> 5) & 127;
    if sample {
        if !(1..=240).contains(&hz) || (pressure > 100 && pressure != 127) {
            return empty;
        }
        if state.is_none() {
            *state = Director::open(world.seed, profile, hz).map(Box::new);
        }
    }
    let Some(d) = state.as_mut() else {
        return empty;
    };
    if d.engine.check_thread_affinity().is_err() {
        return empty;
    }
    if input & 0xe000_0000 == COST {
        let Some(cost) = RenderCost::decode(input) else {
            d.cost = RenderCost::default();
            return empty;
        };
        d.cost = cost;
        return empty;
    }
    if sample {
        d.update(profile, hz, (input >> 2) & 7, pressure);
    } else if input & 0xc000_0000 == RESIZE {
        let size = ((input >> 15) & 0x7fff, input & 0x7fff);
        if size.0 == 0 || size.1 == 0 {
            return empty;
        }
        if size != d.size {
            d.size = size;
            d.governor.on_display_resize(size.0, size.1, d.hz);
        }
    } else if input == 0 {
        d.cost = RenderCost::default();
        if d.engine.pause().is_ok() {
            d.governor.on_pause();
        }
        return empty;
    } else if input != 1 {
        return empty;
    }
    d.report(input == 1)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{
        genesis::Size,
        runtime::{EidolithRuntime, EngineConfig},
        worldforge::WorldKey,
    };

    fn sample(profile: u32, heat: u32, memory: u32) -> u32 {
        SAMPLE | (120 << 12) | (memory << 5) | (heat << 2) | profile
    }

    #[test]
    fn scenery_costs_are_optional_single_use_and_save_neutral() {
        let mut r = EidolithRuntime::new(EngineConfig::default()).unwrap();
        r.vesper_begin_continental(WorldKey {
            seed: 541,
            size: Size::Tiny,
            id: [7; 16],
        })
        .unwrap();
        let before = r.vesper_encode();
        assert_eq!(r.aion_host(sample(3, 0, 25))[6], 3);
        let word = COST | (2 << 27) | (14 << 20) | (28 << 10) | 46;
        let decoded = RenderCost::decode(word).unwrap();
        assert_eq!(
            (decoded.cpu, decoded.gpu, decoded.charge, decoded.battery),
            (Some(2944), Some(1792), Some(14), Some(true))
        );
        assert!(RenderCost::decode(COST | (115 << 20)).is_none());
        assert!(RenderCost::decode(COST | (3 << 27)).is_none());
        assert!(RenderCost::decode(COST | (127 << 20))
            .unwrap()
            .gpu
            .is_none());
        for _ in 0..24 {
            r.aion_host(word);
            r.aion_host(sample(3, 0, 25));
        }
        let low = r.aion_host(1);
        assert_eq!((low[3], low[4], low[25]), (2, 6, 1));
        for _ in 0..200 {
            r.aion_host(sample(3, 0, 25));
        }
        assert_eq!(r.aion_host(1)[3], 0);
        for _ in 0..24 {
            r.aion_host(COST | (127 << 20) | (800 << 10));
            r.aion_host(sample(3, 0, 25));
        }
        assert!(r.aion_host(1)[3] > 0);
        let critical = r.aion_host(sample(3, 4, 28));
        assert_eq!((critical[6], critical[25]), (0, 0));
        assert_eq!(r.vesper_encode(), before);
    }
    #[test]
    fn governor_affects_only_spare_work_and_presentation() {
        let mut stable = EidolithRuntime::new(EngineConfig::default()).unwrap();
        let mut varied = EidolithRuntime::new(EngineConfig::default()).unwrap();
        let key = WorldKey {
            seed: 541,
            size: Size::Tiny,
            id: [7; 16],
        };
        for r in [&mut stable, &mut varied] {
            r.vesper_begin_continental(key).unwrap();
        }
        assert_eq!(varied.aion_host(1), [0; 28]);
        assert_eq!(varied.aion_host(sample(2, 0, 115)), [0; 28]);
        for p in 0..4 {
            let d = varied.aion_host(sample(p, 0, 25));
            assert_eq!(&d[..4], &[AION, 255, p as i32, 0]);
            assert_eq!(d[6], p as i32);
        }
        assert_eq!(
            &varied.aion_host(RESIZE | (1482 << 15) | 1536)[9..12],
            &[1482, 1536, 120]
        );
        assert_eq!(varied.aion_host(RESIZE | 1536), [0; 28]);
        let hot = varied.aion_host(sample(3, 4, 33));
        assert_eq!(&hot[3..8], &[5, 5, 0, 0, 0]);
        for t in 0..2200 {
            if t == 120 {
                assert_eq!(varied.aion_host(1)[3], 5);
                varied.aion_host(0);
            }
            if t % 6 == 0 {
                // Changing profiles resets the engine's recovery streak. Hold
                // one for 60 observations per pressure level after resume.
                varied.aion_host(sample(if t < 120 { t % 4 } else { 2 }, 0, 25));
            }
            let step = if t % 60 < 30 { 0.5 } else { -0.5 };
            assert_eq!(
                stable.vesper_step_tick(step, t % 100 == 0),
                varied.vesper_step_tick(step, t % 100 == 0)
            );
        }
        let record = varied.aion_host(1);
        assert_eq!(record[12], 64);
        assert!(record[13] <= record[14] && record[14] <= record[15]);
        assert_eq!(&record[17..19], &[0, 0]);
        assert_eq!(record[3], 0);
        let save = varied.vesper_encode();
        assert_eq!(save, stable.vesper_encode());
        assert!(varied.vesper_decode(&save[..12]).is_err());
        let after = varied.aion_host(1);
        assert_eq!(after[..23], record[..23]);
        assert!(after[23] >= 0 && after[24] == -1);
        varied.vesper_decode(&save).unwrap();
        assert_eq!(varied.aion_host(1), [0; 28]);
        assert_eq!(varied.vesper_encode(), save);
        varied.aion_host(sample(1, 0, 33));
        assert!(varied.aion_host(1)[24] >= 0);
        varied.shutdown();
        assert_eq!(varied.aion_host(sample(3, 0, 33)), [0; 28]);
    }

    #[test]
    fn missing_or_late_signals_and_view_changes_are_bounded() {
        let mut r = EidolithRuntime::new(EngineConfig::default()).unwrap();
        r.vesper_begin(18);
        for _ in 0..3 {
            r.aion_host(sample(2, 7, 127));
        }
        assert_eq!(r.aion_host(1)[3], 1);
        assert_eq!(r.aion_host(sample(3, 0, 95))[5], 0);
        assert_eq!(r.aion_host(SAMPLE | 0x0040_0000), [0; 28]);
        assert_eq!(r.aion_host(u32::MAX), [0; 28]);
        r.aion_host(0);
        let d = r.aion_host(sample(1, 0, 100));
        assert_eq!(&d[2..6], &[1, 5, 5, 0]);
    }
}
