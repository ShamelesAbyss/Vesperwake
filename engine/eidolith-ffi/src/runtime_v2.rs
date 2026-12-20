//! Additive C ABI v2 exports for the unified `EidolithRuntime`.
//!
//! Thread-affinity and ownership contract (eliminates simulation/audio mutable aliasing):
//! - `EidolithRuntime` handle (simulation/main thread ONLY):
//!   `eidolith_runtime_create_v2`, `eidolith_runtime_step_v2`,
//!   `eidolith_runtime_set_audio_paused_v2`, `eidolith_runtime_export_sentinel_json_v2`,
//!   `eidolith_runtime_destroy_v2`.
//! - `EidolithAudioStream` handle (extracted ONCE via `eidolith_runtime_take_audio_stream_v2`,
//!   owned exclusively by the real-time audio callback thread):
//!   `eidolith_audio_stream_render_v2`, `eidolith_audio_stream_destroy_v2`.
//! - Because both handles communicate solely through `Arc<AudioChannel<128>>`, destroying
//!   `EidolithRuntime` before `EidolithAudioStream` safely signals shutdown and leaves zero
//!   dangling references or concurrent mutable aliasing.
//!
//! Never unwinds across the C ABI boundary.

#![deny(unsafe_op_in_unsafe_fn)]

use eidolith::aegis::{ResponsePolicy, SaveSealStatus};
use eidolith::kinetic::MoveIntent;
use eidolith::resonance::{AudioFocusState, SoundId};
use eidolith::runtime::{EidolithAudioStream, EidolithRuntime, EngineConfig, RuntimeFrameInput};
use eidolith::sentinel::{LifecycleState, WorkloadKind};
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
    pub world_preset: u32, // 0..=6 (Tiny..Titanic)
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

/// Allocate a unified `EidolithRuntime` handle (simulation/main thread owner).
/// Returns null on invalid config or error.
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

/// Extract exclusive ownership of the audio consumer stream (call at most ONCE).
/// Thread affinity: call on simulation/init thread before starting the audio callback thread.
/// Returns null if `handle` is null or if the stream was already taken.
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime` exclusively accessed by this call.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_take_audio_stream_v2(
    handle: *mut EidolithRuntime,
) -> *mut EidolithAudioStream {
    if handle.is_null() {
        return std::ptr::null_mut();
    }
    let res = catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        rt.take_audio_stream().map(|s| Box::into_raw(Box::new(s)))
    }));
    res.ok().flatten().unwrap_or(std::ptr::null_mut())
}

/// Request out-of-band audio pause/resume (guaranteed delivered even if voice queue is full).
/// Thread affinity: simulation/main thread.
///
/// # Safety
/// `handle` must be a live `EidolithRuntime` exclusively accessed by this call.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_set_audio_paused_v2(
    handle: *mut EidolithRuntime,
    paused: u8,
) -> i32 {
    if handle.is_null() {
        return -1;
    }
    let res = catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        rt.set_audio_paused(paused != 0);
    }));
    if res.is_ok() {
        0
    } else {
        -8
    }
}

/// Destroy an `EidolithRuntime` (signals audio shutdown first). Null-safe.
/// Thread affinity: simulation/main thread.
///
/// # Safety
/// `handle` must be null or a live pointer previously returned by `eidolith_runtime_create_v2`
/// and not yet destroyed.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_destroy_v2(handle: *mut EidolithRuntime) {
    if !handle.is_null() {
        let _ = catch_unwind(AssertUnwindSafe(|| unsafe {
            let mut rt = Box::from_raw(handle);
            rt.shutdown();
            drop(rt);
        }));
    }
}

/// Render interleaved stereo PCM samples from the exclusive `EidolithAudioStream`.
/// Zero allocations, non-blocking, safe on AAudio/Oboe callback thread.
///
/// # Safety
/// `stream` must be a live `EidolithAudioStream` owned exclusively by the audio thread;
/// `out_stereo` must be writable for `frames * 2` floats.
#[no_mangle]
pub unsafe extern "C" fn eidolith_audio_stream_render_v2(
    stream: *mut EidolithAudioStream,
    out_stereo: *mut f32,
    frames: usize,
) -> i32 {
    if stream.is_null() || (frames > 0 && out_stereo.is_null()) {
        return -1;
    }
    let Some(sample_count) = frames.checked_mul(2) else {
        return -2;
    };
    let res = catch_unwind(AssertUnwindSafe(|| {
        let s = unsafe { &mut *stream };
        let slice = if sample_count == 0 {
            &mut [][..]
        } else {
            unsafe { slice::from_raw_parts_mut(out_stereo, sample_count) }
        };
        s.render_interleaved_stereo(slice);
    }));
    if res.is_ok() {
        0
    } else {
        -8
    }
}

/// Destroy an `EidolithAudioStream` after the audio callback has stopped. Null-safe.
///
/// # Safety
/// `stream` must be null or a live pointer from `eidolith_runtime_take_audio_stream_v2`,
/// with no concurrent callback still invoking `eidolith_audio_stream_render_v2`.
#[no_mangle]
pub unsafe extern "C" fn eidolith_audio_stream_destroy_v2(stream: *mut EidolithAudioStream) {
    if !stream.is_null() {
        let _ = catch_unwind(AssertUnwindSafe(|| unsafe {
            drop(Box::from_raw(stream));
        }));
    }
}

/// Advance the unified runtime by one host frame. Returns `0` on success, negative on error.
/// Thread affinity: simulation/main thread.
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
        rt.set_lifecycle_state(LifecycleState::from_u8(inp.reserved[0]));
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

/// Export SENTINEL telemetry JSON into caller buffer. Returns bytes written, or negative on error.
/// Thread affinity: simulation/main thread.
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

/// Synchronize authoritative world/hero/inventory state into STRATA, KINETIC, and AEGIS.
/// Thread affinity: simulation/main thread.
///
/// # Safety
/// `handle` must be a live `EidolithRuntime` exclusively accessed by this call.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_sync_world_v2(
    handle: *mut EidolithRuntime,
    seed: u64,
    player_x: i64,
    player_y: i64,
    hp: u64,
    inv_count: u64,
) -> i32 {
    if handle.is_null() {
        return -1;
    }
    let res = catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        rt.sync_world_state(seed, player_x, player_y, hp, inv_count);
    }));
    if res.is_ok() {
        0
    } else {
        -8
    }
}

/// Validate mining/placement reach via AEGIS, commit sparse edit in STRATA, and dispatch RESONANCE audio.
/// Returns committed revision `>= 1` on success, or negative error code (`-2` out of reach).
/// Thread affinity: simulation/main thread.
///
/// # Safety
/// `handle` must be a live `EidolithRuntime` exclusively accessed by this call.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_apply_tile_edit_v2(
    handle: *mut EidolithRuntime,
    tile_x: i64,
    tile_y: i64,
    new_material: u16,
    player_x: f32,
    player_y: f32,
) -> i64 {
    if handle.is_null() {
        return -1;
    }
    let res = catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        rt.apply_tile_edit(tile_x, tile_y, new_material, player_x, player_y)
    }));
    match res {
        Ok(Ok(rev)) => rev.min(i64::MAX as u64) as i64,
        Ok(Err(_)) => -2,
        Err(_) => -8,
    }
}

/// Atomic tile-edit transaction with monotonic `event_id` deduplication.
/// Rejects `event_id == 0`, stale/replayed IDs, and out-of-reach edits with `-2`
/// without mutating terrain, counters, or queuing RESONANCE audio.
/// Thread affinity: simulation/main thread.
///
/// # Safety
/// `handle` must be a live `EidolithRuntime` exclusively accessed by this call.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_apply_tile_edit_event_v2(
    handle: *mut EidolithRuntime,
    event_id: u64,
    tile_x: i64,
    tile_y: i64,
    new_material: u16,
    player_x: f32,
    player_y: f32,
) -> i64 {
    if handle.is_null() {
        return -1;
    }
    let res = catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        rt.apply_tile_edit_with_event_id(event_id, tile_x, tile_y, new_material, player_x, player_y)
    }));
    match res {
        Ok(Ok(rev)) => rev.min(i64::MAX as u64) as i64,
        Ok(Err(_)) => -2,
        Err(_) => -8,
    }
}

/// Queue a real gameplay sound event into RESONANCE (`0`=Footstep, `1`=Jump, `2`=Landing,
/// `3`=MiningImpact, `4`=CaveAmbience).
/// Thread affinity: simulation/main thread.
///
/// # Safety
/// `handle` must be a live `EidolithRuntime` exclusively accessed by this call.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_play_sound_v2(
    handle: *mut EidolithRuntime,
    sound_id: u32,
    priority: u8,
    gain: f32,
    dx: f32,
    dy: f32,
) -> i32 {
    if handle.is_null() {
        return -1;
    }
    let sound = match sound_id {
        0 => SoundId::Footstep,
        1 => SoundId::Jump,
        2 => SoundId::Landing,
        3 => SoundId::MiningImpact,
        4 => SoundId::CaveAmbience,
        _ => return -2,
    };
    let res = catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        rt.play_gameplay_sound(sound, priority, gain, dx, dy)
    }));
    match res {
        Ok(true) => 0,
        Ok(false) => -3, // Queue full (non-blocking drop)
        Err(_) => -8,
    }
}

/// Seal serialized save payload with AEGIS HMAC-SHA256 into `out_tag_32` (32 bytes).
/// Thread affinity: simulation/main thread.
///
/// # Safety
/// `handle`, `payload` (for `payload_len` bytes), and `out_tag_32` (32 bytes) must be valid and disjoint.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_seal_save_v2(
    handle: *mut EidolithRuntime,
    payload: *const u8,
    payload_len: usize,
    out_tag_32: *mut u8,
) -> i32 {
    if handle.is_null() || out_tag_32.is_null() || (payload_len > 0 && payload.is_null()) {
        return -1;
    }
    let res = catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &*handle };
        let data = if payload_len == 0 {
            &[][..]
        } else {
            unsafe { slice::from_raw_parts(payload, payload_len) }
        };
        let tag = rt.seal_save_bytes(data);
        unsafe {
            std::ptr::copy_nonoverlapping(tag.as_ptr(), out_tag_32, 32);
        }
    }));
    if res.is_ok() {
        0
    } else {
        -8
    }
}

/// Verify serialized save payload against 32-byte AEGIS HMAC-SHA256 tag.
/// Returns `1` = Valid, `0` = QuarantinedMismatch, negative = invalid arguments/error.
/// Thread affinity: simulation/main thread.
///
/// # Safety
/// `handle`, `payload` (for `payload_len` bytes), and `tag_32` (32 bytes) must be valid.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_verify_save_v2(
    handle: *mut EidolithRuntime,
    payload: *const u8,
    payload_len: usize,
    tag_32: *const u8,
) -> i32 {
    if handle.is_null() || tag_32.is_null() || (payload_len > 0 && payload.is_null()) {
        return -1;
    }
    let res = catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &*handle };
        let data = if payload_len == 0 {
            &[][..]
        } else {
            unsafe { slice::from_raw_parts(payload, payload_len) }
        };
        let mut tag = [0u8; 32];
        unsafe {
            std::ptr::copy_nonoverlapping(tag_32, tag.as_mut_ptr(), 32);
        }
        match rt.verify_save_bytes(data, &tag) {
            SaveSealStatus::Valid => 1,
            SaveSealStatus::QuarantinedMismatch => 0,
        }
    }));
    res.unwrap_or(-8)
}

/// Record the most recently completed GPU pass duration (microseconds) from async timestamp queries.
/// Pass `has_sample == 0` when hardware timestamps are unavailable (exports `"unmeasured"`).
/// Thread affinity: simulation/main thread.
///
/// # Safety
/// `handle` must be a live `EidolithRuntime` exclusively accessed by this call.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_set_gpu_duration_us_v2(
    handle: *mut EidolithRuntime,
    has_sample: u8,
    gpu_us: u64,
) -> i32 {
    if handle.is_null() {
        return -1;
    }
    let res = catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        rt.set_last_gpu_duration_us(if has_sample != 0 { Some(gpu_us) } else { None });
    }));
    if res.is_ok() {
        0
    } else {
        -8
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::thread;

    #[test]
    fn split_ownership_runtime_c_abi_v2_concurrent_threads_and_safe_teardown() {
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

        // Single-use extraction: second call MUST return null.
        let audio_ptr = unsafe { eidolith_runtime_take_audio_stream_v2(rt) };
        assert!(!audio_ptr.is_null());
        assert!(unsafe { eidolith_runtime_take_audio_stream_v2(rt) }.is_null());

        // Send exclusive audio pointer to dedicated audio thread.
        let audio_addr = audio_ptr as usize;
        let audio_thread = thread::spawn(move || {
            let s = audio_addr as *mut EidolithAudioStream;
            let mut pcm = [0.0f32; 256];
            for _ in 0..400 {
                let rc = unsafe { eidolith_audio_stream_render_v2(s, pcm.as_mut_ptr(), 128) };
                assert_eq!(rc, 0);
                assert!(pcm.iter().all(|v| v.is_finite() && v.abs() <= 1.0));
                thread::yield_now();
            }
            // Wait until runtime destruction propagates shutdown, then confirm silence.
            let mut final_buf = [1.0f32; 128];
            let mut silenced = false;
            for _ in 0..2000 {
                assert_eq!(
                    unsafe { eidolith_audio_stream_render_v2(s, final_buf.as_mut_ptr(), 64) },
                    0
                );
                if final_buf.iter().all(|&v| v == 0.0) {
                    silenced = true;
                    break;
                }
                thread::yield_now();
            }
            assert!(silenced, "audio stream did not silence after runtime destroy");
            unsafe { eidolith_audio_stream_destroy_v2(s) };
        });

        // Simulation thread concurrently steps runtime & pauses/resumes audio.
        let mut out = EidolithRuntimeStepOutputV2::default();
        for f in 0..200u64 {
            let inp = EidolithRuntimeStepInputV2 {
                abi_version: EIDOLITH_RUNTIME_V2_ABI_VERSION,
                struct_size: size_of::<EidolithRuntimeStepInputV2>() as u32,
                timestamp_us: (f + 1) * 8_333,
                display_hz: 120,
                audio_focus: if f == 100 { 1 } else { 0 },
                move_x: 1.0,
                ..Default::default()
            };
            assert_eq!(unsafe { eidolith_runtime_step_v2(rt, &inp, &mut out) }, 0);
            assert!(out.resident_chunks <= 16);
        }
        assert_eq!(unsafe { eidolith_runtime_set_audio_paused_v2(rt, 1) }, 0);

        let mut json_buf = [0u8; 2048];
        let written = unsafe {
            eidolith_runtime_export_sentinel_json_v2(rt, json_buf.as_mut_ptr(), json_buf.len())
        };
        assert!(written > 0);
        let text = std::str::from_utf8(&json_buf[..written as usize]).unwrap();
        assert!(text.contains("\"total_frames\":200"));

        // Intentionally destroy runtime BEFORE audio thread destroys audio stream.
        unsafe { eidolith_runtime_destroy_v2(rt) };
        audio_thread.join().unwrap();
    }

    #[test]
    fn authoritative_edit_sound_and_save_seal_c_abi_v2() {
        let cfg = EidolithRuntimeConfigV2 {
            abi_version: EIDOLITH_RUNTIME_V2_ABI_VERSION,
            struct_size: size_of::<EidolithRuntimeConfigV2>() as u32,
            seed: 9001,
            world_preset: 2,
            max_resident_chunks: 16,
            display_hz: 120,
            sim_tick_hz: 60,
            frame_arena_bytes: 32 * 1024,
            sample_rate_hz: 48_000.0,
        };
        let rt = unsafe { eidolith_runtime_create_v2(&cfg) };
        assert!(!rt.is_null());

        assert_eq!(unsafe { eidolith_runtime_sync_world_v2(rt, 9001, 10, 20, 100, 12) }, 0);
        // Out-of-reach edit rejected by AEGIS invariant checker.
        assert_eq!(
            unsafe { eidolith_runtime_apply_tile_edit_v2(rt, 500, 500, 0, 10.0, 20.0) },
            -2
        );
        // Valid mining edit commits revision >= 1 and queues RESONANCE sound.
        let rev = unsafe { eidolith_runtime_apply_tile_edit_v2(rt, 11, 20, 0, 10.0, 20.0) };
        assert!(rev >= 1);
        assert_eq!(unsafe { eidolith_runtime_play_sound_v2(rt, 1, 5, 0.8, 0.0, 0.0) }, 0);
        assert_eq!(unsafe { eidolith_runtime_play_sound_v2(rt, 99, 5, 0.8, 0.0, 0.0) }, -2);

        let payload = b"vesperwake-v002-save-fixture";
        let mut tag = [0u8; 32];
        assert_eq!(
            unsafe {
                eidolith_runtime_seal_save_v2(rt, payload.as_ptr(), payload.len(), tag.as_mut_ptr())
            },
            0
        );
        assert_eq!(
            unsafe {
                eidolith_runtime_verify_save_v2(rt, payload.as_ptr(), payload.len(), tag.as_ptr())
            },
            1
        );
        let tampered = b"vesperwake-v002-save-FIXTURE";
        assert_eq!(
            unsafe {
                eidolith_runtime_verify_save_v2(rt, tampered.as_ptr(), tampered.len(), tag.as_ptr())
            },
            0
        );

        unsafe { eidolith_runtime_destroy_v2(rt) };
    }
}
