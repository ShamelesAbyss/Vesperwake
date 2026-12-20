//! Additive C ABI v2 exports for the unified `EidolithRuntime`.
//!
//! Never unwinds across the C ABI boundary. Every exported function validates
//! null pointers, ABI version, struct size, and integer bounds before touching state.

#![deny(unsafe_op_in_unsafe_fn)]

use eidolith::aegis::ResponsePolicy;
use eidolith::kinetic::MoveIntent;
use eidolith::resonance::AudioFocusState;
use eidolith::runtime::{EidolithRuntime, EngineConfig, RuntimeFrameInput};
use eidolith::sentinel::WorkloadKind;
use eidolith::strata::WorldSizePreset;
use eidolith::velocity::ThermalState;
use std::mem::size_of;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::slice;

pub const EIDOLITH_RUNTIME_V2_ABI_VERSION: u32 = 2;

#[repr(C)]
#[derive(Debug, Clone, Copy)]
pub struct EidolithRuntimeConfigV2 {
    pub abi_version: u32,
    pub struct_size: u32,
    pub seed: u64,
    pub world_preset: u32,       // 0..=6 (Tiny..Titanic)
    pub max_resident_chunks: u32,
    pub display_hz: u32,
    pub sim_tick_hz: u32,
    pub frame_arena_bytes: u32,
    pub sample_rate_hz: f32,
}

#[repr(C)]
#[derive(Debug, Clone, Copy, Default)]
pub struct EidolithRuntimeStepInputV2 {
    pub abi_version: u32,
    pub struct_size: u32,
    pub timestamp_us: u64,
    pub display_hz: u32,
    pub thermal_severity: u8,
    pub audio_focus: u8, // 0=Gain, 1=Duck, 2=Loss
    pub jump_pressed: u8,
    pub jump_held: u8,
    pub fold_transition: u8,
    pub reserved: [u8; 3],
    pub move_x: f32,
    pub move_y: f32,
}

#[repr(C)]
#[derive(Debug, Clone, Copy, Default)]
pub struct EidolithRuntimeStepOutputV2 {
    pub abi_version: u32,
    pub struct_size: u32,
    pub sim_ticks_run: u32,
    pub cpu_duration_us: u32,
    pub aegis_overhead_ns: u64,
    pub resident_chunks: u32,
    pub quality_scale: f32,
    pub render_alpha: f32,
    pub over_budget: u8,
    pub reserved: [u8; 3],
    pub player_anchor_x: i64,
    pub player_anchor_y: i64,
}

fn preset_from_u32(v: u32) -> WorldSizePreset {
    match v {
        0 => WorldSizePreset::Tiny,
        1 => WorldSizePreset::Small,
        2 => WorldSizePreset::Medium,
        3 => WorldSizePreset::Large,
        4 => WorldSizePreset::Vast,
        5 => WorldSizePreset::Colossal,
        _ => WorldSizePreset::Titanic,
    }
}

/// Allocate a unified `EidolithRuntime` handle. Returns null on invalid config or error.
///
/// # Safety
/// `config` must point to a valid, initialized `EidolithRuntimeConfigV2` for the call duration.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_create_v2(
    config: *const EidolithRuntimeConfigV2,
) -> *mut EidolithRuntime {
    if config.is_null() {
        return std::ptr::null_mut();
    }
    let cfg = unsafe { &*config };
    if cfg.abi_version != EIDOLITH_RUNTIME_V2_ABI_VERSION
        || cfg.struct_size as usize != size_of::<EidolithRuntimeConfigV2>()
    {
        return std::ptr::null_mut();
    }
    let res = catch_unwind(AssertUnwindSafe(|| {
        EidolithRuntime::new(EngineConfig {
            seed: cfg.seed,
            world_preset: preset_from_u32(cfg.world_preset),
            max_resident_chunks: (cfg.max_resident_chunks as usize).max(4),
            display_hz: cfg.display_hz.max(1),
            sim_tick_hz: cfg.sim_tick_hz.max(1),
            frame_arena_bytes: (cfg.frame_arena_bytes as usize).max(4096),
            sample_rate_hz: cfg.sample_rate_hz,
            aegis_policy: ResponsePolicy::ObserveOnly,
            workload: WorkloadKind::PlayableEngineValidation,
        })
    }));
    match res {
        Ok(Ok(rt)) => Box::into_raw(Box::new(rt)),
        _ => std::ptr::null_mut(),
    }
}

/// Destroy an `EidolithRuntime` created by `eidolith_runtime_create_v2`. Null-safe.
///
/// # Safety
/// `handle` must be null or a live pointer previously returned by `eidolith_runtime_create_v2`
/// and not yet destroyed.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_destroy_v2(handle: *mut EidolithRuntime) {
    if !handle.is_null() {
        let _ = catch_unwind(AssertUnwindSafe(|| unsafe {
            drop(Box::from_raw(handle));
        }));
    }
}

/// Advance the unified runtime by one host frame. Returns `0` on success, negative on error.
///
/// # Safety
/// `handle`, `input`, and `output` must be non-null, disjoint, and valid for their respective types.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_step_v2(
    handle: *mut EidolithRuntime,
    input: *const EidolithRuntimeStepInputV2,
    output: *mut EidolithRuntimeStepOutputV2,
) -> i32 {
    if handle.is_null() || input.is_null() || output.is_null() {
        return -1;
    }
    let inp = unsafe { &*input };
    if inp.abi_version != EIDOLITH_RUNTIME_V2_ABI_VERSION
        || inp.struct_size as usize != size_of::<EidolithRuntimeStepInputV2>()
    {
        return -2;
    }
    let res = catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        let focus = match inp.audio_focus {
            1 => AudioFocusState::Duck,
            2 => AudioFocusState::Loss,
            _ => AudioFocusState::Gain,
        };
        let out = rt.step_frame(RuntimeFrameInput {
            timestamp_us: inp.timestamp_us,
            display_hz: inp.display_hz.max(1),
            thermal_state: ThermalState::from_android_severity(inp.thermal_severity),
            move_intent: MoveIntent {
                move_x: inp.move_x,
                move_y: inp.move_y,
                jump_pressed: inp.jump_pressed != 0,
                jump_held: inp.jump_held != 0,
            },
            audio_focus: focus,
            gpu_duration_us: None,
            fold_transition: inp.fold_transition != 0,
        });
        EidolithRuntimeStepOutputV2 {
            abi_version: EIDOLITH_RUNTIME_V2_ABI_VERSION,
            struct_size: size_of::<EidolithRuntimeStepOutputV2>() as u32,
            sim_ticks_run: out.sim_ticks_run,
            cpu_duration_us: out.cpu_duration_us.min(u32::MAX as u64) as u32,
            aegis_overhead_ns: out.aegis_overhead_ns,
            resident_chunks: out.resident_chunks.min(u32::MAX as usize) as u32,
            quality_scale: out.pacing.quality_scale,
            render_alpha: out.pacing.render_alpha,
            over_budget: u8::from(out.pacing.over_budget),
            reserved: [0; 3],
            player_anchor_x: out.player_anchor.x,
            player_anchor_y: out.player_anchor.y,
        }
    }));
    match res {
        Ok(out) => {
            unsafe { *output = out };
            0
        }
        Err(_) => -8,
    }
}

/// Render interleaved stereo PCM samples into caller buffer (zero allocations).
///
/// # Safety
/// `handle` must be valid; `out_stereo` must be writable for `frames * 2` floats.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_render_audio_v2(
    handle: *mut EidolithRuntime,
    out_stereo: *mut f32,
    frames: usize,
) -> i32 {
    if handle.is_null() || (frames > 0 && out_stereo.is_null()) {
        return -1;
    }
    let Some(sample_count) = frames.checked_mul(2) else {
        return -2;
    };
    let res = catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        let slice = if sample_count == 0 {
            &mut [][..]
        } else {
            unsafe { slice::from_raw_parts_mut(out_stereo, sample_count) }
        };
        rt.render_audio(slice);
    }));
    if res.is_ok() { 0 } else { -8 }
}

/// Export SENTINEL telemetry JSON into caller buffer. Returns bytes written, or negative on error.
///
/// # Safety
/// `handle` must be valid; `out_buf` must be writable for `out_cap` bytes.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_export_sentinel_json_v2(
    handle: *mut EidolithRuntime,
    out_buf: *mut u8,
    out_cap: usize,
) -> i32 {
    if handle.is_null() || out_buf.is_null() || out_cap == 0 {
        return -1;
    }
    let res = catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        let json = rt.export_sentinel_json();
        let bytes = json.as_bytes();
        if bytes.len() > out_cap {
            return Err(-3);
        }
        unsafe {
            std::ptr::copy_nonoverlapping(bytes.as_ptr(), out_buf, bytes.len());
        }
        Ok(bytes.len() as i32)
    }));
    match res {
        Ok(Ok(n)) => n,
        Ok(Err(code)) => code,
        Err(_) => -8,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn runtime_c_abi_v2_roundtrip_lifecycle() {
        let cfg = EidolithRuntimeConfigV2 {
            abi_version: EIDOLITH_RUNTIME_V2_ABI_VERSION,
            struct_size: size_of::<EidolithRuntimeConfigV2>() as u32,
            seed: 42,
            world_preset: 6, // Titanic
            max_resident_chunks: 16,
            display_hz: 120,
            sim_tick_hz: 60,
            frame_arena_bytes: 32 * 1024,
            sample_rate_hz: 48_000.0,
        };
        let rt = unsafe { eidolith_runtime_create_v2(&cfg) };
        assert!(!rt.is_null());

        let inp = EidolithRuntimeStepInputV2 {
            abi_version: EIDOLITH_RUNTIME_V2_ABI_VERSION,
            struct_size: size_of::<EidolithRuntimeStepInputV2>() as u32,
            timestamp_us: 16_666,
            display_hz: 120,
            move_x: 1.0,
            ..Default::default()
        };
        let mut out = EidolithRuntimeStepOutputV2::default();
        assert_eq!(unsafe { eidolith_runtime_step_v2(rt, &inp, &mut out) }, 0);
        assert!(out.resident_chunks <= 16);

        let mut pcm = [0.0f32; 256];
        assert_eq!(unsafe { eidolith_runtime_render_audio_v2(rt, pcm.as_mut_ptr(), 128) }, 0);
        assert!(pcm.iter().all(|s| s.is_finite()));

        let mut json_buf = [0u8; 2048];
        let written = unsafe {
            eidolith_runtime_export_sentinel_json_v2(rt, json_buf.as_mut_ptr(), json_buf.len())
        };
        assert!(written > 0);
        let text = std::str::from_utf8(&json_buf[..written as usize]).unwrap();
        assert!(text.contains("\"total_frames\":1"));

        unsafe { eidolith_runtime_destroy_v2(rt) };
    }
}
