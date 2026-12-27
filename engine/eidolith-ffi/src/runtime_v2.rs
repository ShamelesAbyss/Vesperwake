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

/// Begin a new authoritative world session (invalidates stale edit requests from prior worlds).
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime` exclusively accessed by this call.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_begin_world_session_v2(
    handle: *mut EidolithRuntime,
    seed: u64,
) -> u64 {
    if handle.is_null() {
        return 0;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        rt.begin_world_session(seed)
    }))
    .unwrap_or(0)
}

/// QA negative-control hook to force native rejection of all tile edits.
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime` exclusively accessed by this call.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_set_qa_reject_edits_v2(
    handle: *mut EidolithRuntime,
    reject: u8,
) -> i32 {
    if handle.is_null() {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        rt.set_qa_force_reject_edits(reject != 0);
        0
    }))
    .unwrap_or(-8)
}

/// Authoritative pre-commit gate verifying session, monotonic event_id, QA reject flag, and reach.
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime` exclusively accessed by this call.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_authorize_tile_edit_v2(
    handle: *mut EidolithRuntime,
    session_id: u64,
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
        rt.authorize_tile_edit(session_id, event_id, tile_x, tile_y, new_material, player_x, player_y)
    }));
    match res {
        Ok(Ok(rev)) => rev.min(i64::MAX as u64) as i64,
        Ok(Err(_)) => -2,
        Err(_) => -8,
    }
}

/// Authoritative deterministic 4-substep kinematic step executed in Rust/KINETIC.
/// Writes `[x, y, vy]` into `out_state[0..3]` and `grounded`/`jump_held` bitflags in return value
/// (bit 0 = grounded, bit 1 = jump_held; negative on error).
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime`; `out_state` must be writable for 3 `f64`s.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_step_authoritative_body_v2(
    handle: *mut EidolithRuntime,
    x: f64,
    y: f64,
    vy: f64,
    jump_held: u8,
    move_axis: f64,
    jump_pressed: u8,
    solid_mask_5x5: u32,
    out_state: *mut f64,
) -> i32 {
    if handle.is_null() || out_state.is_null() {
        return -1;
    }
    let res = catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        let (nx, ny, nvy, njh, ng) = rt.step_authoritative_body(
            x,
            y,
            vy,
            jump_held != 0,
            move_axis,
            jump_pressed != 0,
            solid_mask_5x5,
        );
        unsafe {
            *out_state.add(0) = nx;
            *out_state.add(1) = ny;
            *out_state.add(2) = nvy;
        }
        (i32::from(ng)) | (i32::from(njh) << 1)
    }));
    res.unwrap_or(-8)
}

/// Update RESONANCE channel volume sliders (0..=100) and mute flag out-of-band.
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime` exclusively accessed by this call.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_set_audio_volumes_v2(
    handle: *mut EidolithRuntime,
    master: u8,
    music: u8,
    ambience: u8,
    sfx: u8,
    muted: u8,
) -> i32 {
    if handle.is_null() {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        rt.set_audio_volumes(master, music, ambience, sfx, muted != 0);
        0
    }))
    .unwrap_or(-8)
}

/// Set independent call volume without changing the existing volume ABI.
///
/// # Safety
/// `handle` must be null or a live runtime exclusively accessed by this call.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_set_audio_mix_v2(
    handle:*mut EidolithRuntime, master:u8, music:u8, ambience:u8, sfx:u8, calls:u8, muted:u8,
) -> i32 {
    if handle.is_null() {return -1}
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        rt.set_audio_mix([master,music,ambience,sfx,calls],muted!=0);
        0
    })).unwrap_or(-8)
}

/// Update RESONANCE procedural music layer out-of-band (0=off, 1=lanternfen, 2=steppe, 3=cave, 4=night).
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime`.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_set_music_state_v2(
    handle: *mut EidolithRuntime,
    track_id: u8,
    target_gain_pct: u8,
) -> i32 {
    if handle.is_null() {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        rt.set_music_state(track_id, target_gain_pct);
        0
    }))
    .unwrap_or(-8)
}

/// Update RESONANCE biome ambience & surface rain layer out-of-band.
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime`.
#[no_mangle]
pub unsafe extern "C" fn eidolith_runtime_set_ambience_state_v2(
    handle: *mut EidolithRuntime,
    biome_id: u8,
    rain_pct: u8,
    underground: u8,
    target_gain_pct: u8,
) -> i32 {
    if handle.is_null() {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        rt.set_ambience_state(biome_id, rain_pct, underground != 0, target_gain_pct);
        0
    }))
    .unwrap_or(-8)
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
        5 => SoundId::Placement,
        6 => SoundId::UiClick,
        7 => SoundId::Craft,
        8 => SoundId::Echo,
        9 => SoundId::Bell,
        10 => SoundId::WayYouMade,
        // 11..17 remain private to native waterworks and committed mining.
        18 => SoundId::MossStep,
        19 => SoundId::EarthStep,
        20 => SoundId::StoneStep,
        21 => SoundId::Swing,
        22 => SoundId::Arrow,
        23 => SoundId::Parry,
        24 => SoundId::CreatureCall,
        25 => SoundId::PackClasp,
        26 => SoundId::Axe,
        27 => SoundId::Hurt,
        // WLD1 kinds 4..43 occupy 128..167. Never truncate unknown host IDs.
        code => match SoundId::visitor_call(code) {
            Some(call) => call,
            None => return -2,
        },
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

// ---------------------------------------------------------------------------
// Single-authority VesperWorld + BellTrial C ABI v2 exports
// ---------------------------------------------------------------------------

/// Start a new authoritative Rust VesperWorld expedition on `seed`. Returns session ID (>= 1).
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime` exclusively accessed by this call.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_begin_v2(handle: *mut EidolithRuntime, seed: i64) -> u64 {
    if handle.is_null() {
        return 0;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        rt.vesper_begin(seed)
    }))
    .unwrap_or(0)
}

/// # Safety
/// A live handle must be accessed exclusively; null reports failure.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_begin_continental_v1(
    handle: *mut EidolithRuntime, seed: i64, high: u64, low: u64, size: u32,
) -> u64 {
    use eidolith::{genesis::Size, worldforge::WorldKey};
    let Some(&size) = Size::ALL.get(size as usize) else { return 0 };
    if handle.is_null() { return 0; }
    let mut id = [0u8; 16];
    id[..8].copy_from_slice(&high.to_be_bytes());
    id[8..].copy_from_slice(&low.to_be_bytes());
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        rt.vesper_begin_continental(WorldKey { id, seed, size }).unwrap_or(0)
    })).unwrap_or(0)
}

/// Create an initial Continental save from a seed without mutating an active session.
/// # Safety
/// out must be writable for cap bytes and remain exclusively borrowed.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_create_continental_save_v1(
    seed: i64, high: u64, low: u64, size: u32, out: *mut u8, cap: usize,
) -> i32 {
    unsafe {eidolith_world_create_continental_save_v2(seed,high,low,size,1,out,cap)}
}

/// Create a detached world. A pre-Chime history owns difficulty but no tools,
/// victory or reward. The player still chooses their blight at the anvil.
/// # Safety
/// The same exclusive buffer requirements as the original factory apply.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_create_continental_save_v2(
    seed:i64,high:u64,low:u64,size:u32,difficulty:u32,out:*mut u8,cap:usize
)->i32{
    unsafe { create_country(seed, high, low, size, difficulty, 2, None, out, cap) }
}

/// New Deep Country slots only. Both UUIDs are independent and nonzero.
/// # Safety
/// As for the normal factory, out must be exclusively writable for cap bytes.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_create_oath_v1(
    seed:i64,high:u64,low:u64,size:u32,difficulty:u32,
    hero_high:u64,hero_low:u64,out:*mut u8,cap:usize
)->i32{
    let hero=((u128::from(hero_high)<<64)|u128::from(hero_low)).to_be_bytes();
    unsafe { create_country(seed,high,low,size,difficulty,2,Some(hero),out,cap) }
}

/// Create only Vesperwake VPC1 revision 4 (C), never a Lab EHS2 session.
/// # Safety
/// Same exclusive destination contract as create_continental_save_v2.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_create_overdrive_v1(
    seed:i64,high:u64,low:u64,size:u32,difficulty:u32,sworn:u32,
    hero_high:u64,hero_low:u64,out:*mut u8,cap:usize
)->i32{
    let id=((u128::from(hero_high)<<64)|u128::from(hero_low)).to_be_bytes();
    let hero=match sworn {
        0 if id==[0;16]=>None,
        1 if id!=[0;16]=>Some(id),
        _=>return -1
    };
    unsafe { create_country(seed,high,low,size,difficulty,
        eidolith::worldforge::watershed::COSMO_RIVER,hero,out,cap) }
}

/// Create only Vesperwake VPC1 revision 5 (U), never a Lab EHS2 session.
/// # Safety
/// Same exclusive destination contract as create_continental_save_v2.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_create_unified_v1(
    seed:i64,high:u64,low:u64,size:u32,difficulty:u32,sworn:u32,
    hero_high:u64,hero_low:u64,out:*mut u8,cap:usize
)->i32{
    let id=((u128::from(hero_high)<<64)|u128::from(hero_low)).to_be_bytes();
    let hero=match sworn {
        0 if id==[0;16]=>None,
        1 if id!=[0;16]=>Some(id),
        _=>return -1
    };
    unsafe { create_country(seed,high,low,size,difficulty,
        eidolith::worldforge::watershed::UNIFIED,hero,out,cap) }
}

/// Opt-in Watershed creation. Require explicit oath status, even for a null UUID.
/// # Safety
/// Same exclusive destination contract as create_continental_save_v2.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_create_watershed_v1(
    seed:i64,high:u64,low:u64,size:u32,difficulty:u32,sworn:u32,
    hero_high:u64,hero_low:u64,out:*mut u8,cap:usize
)->i32{
    let id=((u128::from(hero_high)<<64)|u128::from(hero_low)).to_be_bytes();
    let hero=match sworn {
        0 if id==[0;16]=>None,
        1 if id!=[0;16]=>Some(id),
        _=>return -1
    };
    unsafe { create_country(seed,high,low,size,difficulty,3,hero,out,cap) }
}

#[allow(clippy::too_many_arguments)]
unsafe fn create_country(seed:i64,high:u64,low:u64,size:u32,difficulty:u32,profile:u16,hero:Option<[u8;16]>,out:*mut u8,cap:usize)->i32{
    use eidolith::cataclysm::{Difficulty,History,Blight};
    let Some(&difficulty)=[Difficulty::Easy,Difficulty::Medium,Difficulty::Hard].get(difficulty as usize) else{return -1};
    use eidolith::{genesis::Size, vesper_world::VesperWorld, worldforge::WorldKey};
    let Some(&size) = Size::ALL.get(size as usize) else { return -1 };
    if out.is_null() || cap == 0 { return -1; }
    let mut id = [0u8; 16];
    id[..8].copy_from_slice(&high.to_be_bytes());
    id[8..].copy_from_slice(&low.to_be_bytes());
    catch_unwind(AssertUnwindSafe(|| {
        let key=WorldKey{id,seed,size};
        let world=match hero {
            Some(id)=>VesperWorld::begin_oath_versioned(key,id,profile,1),
            None=>VesperWorld::begin_continental_versioned(key,profile,1),
        };
        let Some(mut world)=world else {return -1};
        if difficulty!=Difficulty::Medium {
            world.wild.history=Some(History::new(eidolith::wild::identity(key),difficulty,Blight::Nullbloom));
        }
        let bytes=world.encode_save();
        if bytes.len() > cap { return -2; }
        unsafe { std::ptr::copy_nonoverlapping(bytes.as_ptr(),out,bytes.len()) };
        bytes.len() as i32
    })).unwrap_or(-3)
}

/// # Safety
/// A non-null handle must refer to a live runtime, with no overlapping accesses.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_profile_v1(handle: *const EidolithRuntime) -> i32 {
    if handle.is_null() { return 0; }
    let rt = unsafe { &*handle };
    if rt.vesper().continental_key().is_some() { 2 } else { 1 }
}

/// # Safety
/// A non-null handle must refer to a live runtime, with no overlapping accesses.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_terrain_query_v1(
    handle: *const EidolithRuntime, x: i32, y: i32, elevation: u8,
) -> i32 {
    if handle.is_null() { return i32::MIN; }
    catch_unwind(AssertUnwindSafe(|| {
        let world = unsafe { &*handle }.vesper();
        if elevation != 0 { world.surface(x) } else { i32::from(world.tile(x, y)) }
    })).unwrap_or(i32::MIN)
}

/// Decode a `VSPR` v1/v2/v3 save into the authoritative Rust VesperWorld. Returns session ID (>= 1) or 0 on failure.
///
/// # Safety
/// `handle` must be valid; `bytes` must be readable for `len` bytes.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_decode_v2(
    handle: *mut EidolithRuntime,
    bytes: *const u8,
    len: usize,
) -> u64 {
    if handle.is_null() || bytes.is_null() || len == 0 {
        return 0;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        let data = unsafe { slice::from_raw_parts(bytes, len) };
        rt.vesper_decode(data).unwrap_or(0)
    }))
    .unwrap_or(0)
}

/// Encode the authoritative Rust VesperWorld into versioned `VSPR` bytes. Returns byte length written or negative on error.
///
/// # Safety
/// `handle` must be valid; `out_buf` must be writable for `out_cap` bytes.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_encode_v2(
    handle: *mut EidolithRuntime,
    out_buf: *mut u8,
    out_cap: usize,
) -> i32 {
    if handle.is_null() || out_buf.is_null() || out_cap == 0 {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &*handle };
        // JNI translates errors to null. Never let a pose the reader would
        // reject rotate either of the player's on-disk generations.
        if !rt.vesper().export_pose_valid() {
            return -2;
        }
        let encoded = rt.vesper_encode();
        if encoded.len() > out_cap {
            return -3;
        }
        unsafe {
            std::ptr::copy_nonoverlapping(encoded.as_ptr(), out_buf, encoded.len());
        }
        encoded.len() as i32
    }))
    .unwrap_or(-8)
}

/// Step one authoritative fixed tick in Rust VesperWorld.
/// Writes `[x, y, vy]` to `out_pose_3` and `[clock_ticks, terrain_epoch, flags]` to `out_meta_3`.
///
/// # Safety
/// `handle`, `out_pose_3`, and `out_meta_3` must be valid and non-aliasing.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_step_tick_v2(
    handle: *mut EidolithRuntime,
    move_axis: f64,
    jump_pressed: u8,
    out_pose_3: *mut f64,
    out_meta_3: *mut i64,
) -> i32 {
    if handle.is_null() || out_pose_3.is_null() || out_meta_3.is_null() {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        let (x, y, vy, ticks, epoch, flags) = rt.vesper_step_tick(move_axis, jump_pressed != 0);
        unsafe {
            *out_pose_3.add(0) = x;
            *out_pose_3.add(1) = y;
            *out_pose_3.add(2) = vy;
            *out_meta_3.add(0) = ticks;
            *out_meta_3.add(1) = epoch;
            *out_meta_3.add(2) = i64::from(flags);
        }
        flags
    }))
    .unwrap_or(-8)
}

/// Authoritative mining work tick in Rust. Returns `MineResult` ordinal.
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime`.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_work_mine_v2(
    handle: *mut EidolithRuntime,
    session_id: u64,
    event_id: u64,
    tx: i32,
    ty: i32,
) -> i32 {
    if handle.is_null() {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        rt.vesper_work_mine(session_id, event_id, tx, ty)
    }))
    .unwrap_or(-8)
}

/// Authoritative placement in Rust. Returns `PlacementStatus` ordinal (`0` = Placed).
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime`.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_place_v2(
    handle: *mut EidolithRuntime,
    session_id: u64,
    event_id: u64,
    tx: i32,
    ty: i32,
    tile: u8,
) -> i32 {
    if handle.is_null() {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        rt.vesper_place(session_id, event_id, tx, ty, tile)
    }))
    .unwrap_or(-8)
}

/// Authoritative recipe craft in Rust (`0`=PRESS_STONE, `1`=KINDLE_LUMEN). Returns `1`/`0`.
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime`.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_craft_v2(
    handle: *mut EidolithRuntime,
    recipe_id: u32,
    amount: i32,
) -> i32 {
    if handle.is_null() {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        i32::from(rt.vesper_craft(recipe_id, amount))
    }))
    .unwrap_or(-8)
}

/// Reads Living Planet mineral/tool state `[tool_tier, flint, copper, iron]` from the authoritative `VesperWorld`.
/// Returns `0` on success, negative on error.
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime`; `out_state_4` must be writable for 4 `i32`s.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_mineral_state_v1(
    handle: *const EidolithRuntime,
    out_state_4: *mut i32,
) -> i32 {
    if handle.is_null() || out_state_4.is_null() {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &*handle };
        let st = rt.vesper_mineral_state();
        unsafe {
            core::ptr::copy_nonoverlapping(st.as_ptr(), out_state_4, 4);
        }
        0
    }))
    .unwrap_or(-8)
}

/// Authoritative Mossbound Pick craft in Rust. Returns `1`/`0`.
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime`.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_craft_pick_v2(handle: *mut EidolithRuntime) -> i32 {
    if handle.is_null() {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        i32::from(rt.vesper_craft_pick())
    }))
    .unwrap_or(-8)
}

/// Authoritative trail camp build in Rust. Returns `1`/`0`.
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime`.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_build_camp_v2(
    handle: *mut EidolithRuntime,
    x0: i32,
    y0: i32,
) -> i32 {
    if handle.is_null() {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        i32::from(rt.vesper_build_camp(x0, y0))
    }))
    .unwrap_or(-8)
}

/// Authoritative switchback step build in Rust. Returns `1`/`0`.
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime`.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_build_switchback_v2(
    handle: *mut EidolithRuntime,
    x0: i32,
    y0: i32,
    dir: i32,
) -> i32 {
    if handle.is_null() {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        i32::from(rt.vesper_build_switchback(x0, y0, dir))
    }))
    .unwrap_or(-8)
}

/// Authoritative pilot cut bore in Rust. Returns `1`/`0`.
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime`.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_pilot_cut_v2(
    handle: *mut EidolithRuntime,
    tx: i32,
    ty: i32,
    dir: i32,
) -> i32 {
    if handle.is_null() {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        i32::from(rt.vesper_pilot_cut(tx, ty, dir))
    }))
    .unwrap_or(-8)
}

/// Authoritative Lumen charge spend in Rust. Returns `1`/`0`.
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime`.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_spend_lumen_v2(handle: *mut EidolithRuntime) -> i32 {
    if handle.is_null() {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        i32::from(rt.vesper_spend_lumen())
    }))
    .unwrap_or(-8)
}

/// Read read-only snapshot from the single Rust VesperWorld authority.
///
/// # Safety
/// `handle`, `out_pose_3`, `out_inv_6`, and `out_meta_4` must be valid.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_read_snapshot_v2(
    handle: *mut EidolithRuntime,
    out_pose_3: *mut f64,
    out_inv_6: *mut i32,
    out_meta_4: *mut i64,
) -> i32 {
    if handle.is_null() || out_pose_3.is_null() || out_inv_6.is_null() || out_meta_4.is_null() {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &*handle };
        let w = rt.vesper();
        unsafe {
            *out_pose_3.add(0) = w.x;
            *out_pose_3.add(1) = w.y;
            *out_pose_3.add(2) = w.vy;
            for (i, &val) in w.inventory.iter().enumerate() {
                *out_inv_6.add(i) = val;
            }
            *out_meta_4.add(0) = w.clock_ticks;
            *out_meta_4.add(1) = w.terrain_epoch;
            *out_meta_4.add(2) = i64::from(w.owns_mossbound_pick);
            *out_meta_4.add(3) = w.lamp_count;
        }
        0
    }))
    .unwrap_or(-8)
}

/// River viewport telemetry. Never produces or loads a viewport itself.
/// # Safety
/// Handle must be live on its owner thread with exclusive access. The output
/// must be disjoint and writable for eight aligned u64s.
#[no_mangle]
pub unsafe extern "C" fn eidolith_river_view_stats_v1(
    handle: *mut EidolithRuntime, out: *mut u64, count: usize,
) -> i32 {
    if handle.is_null() || out.is_null() || count < 8 { return -1; }
    catch_unwind(AssertUnwindSafe(|| {
        let Some(stats) = (unsafe { &*handle }).river_view_stats() else { return 0 };
        unsafe { std::ptr::copy_nonoverlapping(stats.as_ptr(), out, stats.len()); }
        8
    })).unwrap_or(-8)
}

/// QA-only resident viewport counters. No borrowed pages escape the runtime.
/// # Safety
/// A live handle on its owner thread and space for six u64 values are required.
#[cfg(feature = "horizon-comparison")]
#[no_mangle]
pub unsafe extern "C" fn eidolith_horizon_view_stats_v1(
    handle: *mut EidolithRuntime, out: *mut u64, count: usize,
) -> i32 {
    if handle.is_null() || out.is_null() || count < 6 { return -1; }
    catch_unwind(AssertUnwindSafe(|| {
        let Some(stats) = (unsafe { &*handle }).horizon_view_stats() else { return 0 };
        unsafe { std::ptr::copy_nonoverlapping(stats.as_ptr(), out, stats.len()); }
        6
    })).unwrap_or(-8)
}

/// Sample tile IDs directly from the authoritative Rust VesperWorld viewport.
///
/// # Safety
/// `handle` must be valid; `out_cells` must be writable for `cols * rows` bytes.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_sample_viewport_v2(
    handle: *mut EidolithRuntime,
    left: i32,
    top: i32,
    cols: usize,
    rows: usize,
    out_cells: *mut u8,
) -> i32 {
    unsafe { read_field(handle, left, top, cols, rows, out_cells, Plane::Plain) }
}

/// Tile in bits 0..2, natural material in 3..7. Never persist this byte.
///
/// # Safety
/// Same handle, ownership and output contract as eidolith_world_sample_viewport_v2.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_sample_field_v1(
    handle: *mut EidolithRuntime,
    left: i32,
    top: i32,
    cols: usize,
    rows: usize,
    out_cells: *mut u8,
) -> i32 {
    unsafe { read_field(handle, left, top, cols, rows, out_cells, Plane::Classified) }
}

/// Two planes of cols * rows bytes. Returns cells per plane.
/// # Safety
/// The live owner must supply space for both planes and avoid concurrent mutation.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_sample_lit_v1(
    handle: *mut EidolithRuntime,
    left: i32,
    top: i32,
    cols: usize,
    rows: usize,
    out_cells: *mut u8,
) -> i32 {
    unsafe { read_field(handle, left, top, cols, rows, out_cells, Plane::Lit) }
}

/// # Safety
/// A live owner and a writable, exclusive buffer for four u64 values.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_glow_counts_v1(
    handle: *mut EidolithRuntime,
    out: *mut u64,
    capacity: usize,
) -> i32 {
    if handle.is_null() || out.is_null() || capacity < 4 { return -1; }
    catch_unwind(AssertUnwindSafe(|| {
        let stats = unsafe { &*handle }.river_glow_stats();
        unsafe { slice::from_raw_parts_mut(out, 4) }.copy_from_slice(&stats);
        4
    })).unwrap_or(-8)
}

/// Same two-plane read as v1, with high light bits 3..6 holding
/// disturbed pool depth (1..15), zero for natural water and other materials.
/// # Safety
/// Use a live handle under its owner lock and a writable 2 * cols * rows buffer.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_sample_lit_v2(
    handle: *mut EidolithRuntime, left: i32, top: i32, cols: usize, rows: usize, out_cells: *mut u8,
) -> i32 {
    unsafe { read_field(handle, left, top, cols, rows, out_cells, Plane::Basin) }
}

enum Plane { Plain, Classified, Lit, Basin }

unsafe fn read_field(
    handle: *mut EidolithRuntime,
    left: i32,
    top: i32,
    cols: usize,
    rows: usize,
    out_cells: *mut u8,
    plane: Plane,
) -> i32 {
    if handle.is_null() || out_cells.is_null() || cols == 0 || rows == 0 {
        return -1;
    }
    let Some(total) = cols.checked_mul(rows) else {
        return -2;
    };
    if total > 16_384 {
        return -2;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &*handle };
        if matches!(plane, Plane::Basin) {
            let out = unsafe { slice::from_raw_parts_mut(out_cells, 2 * total) };
            return rt.vesper_sample_basin(left, top, cols, rows, out) as i32;
        }
        if matches!(plane, Plane::Lit) {
            let out = unsafe { slice::from_raw_parts_mut(out_cells, 2 * total) };
            return rt.vesper_sample_lit(left, top, cols, rows, out) as i32;
        }
        let slice = unsafe { slice::from_raw_parts_mut(out_cells, total) };
        if matches!(plane, Plane::Classified) {
            rt.vesper_sample_field(left, top, cols, rows, slice) as i32
        } else {
            rt.vesper_sample_viewport(left, top, cols, rows, slice) as i32
        }
    }))
    .unwrap_or(-8)
}

/// Begin the authoritative Bell Below trial inside Rust. Returns `1`/`0`.
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime`.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_bell_begin_v2(
    handle: *mut EidolithRuntime,
    x: i32,
    y: i32,
    lamp_x: i32,
    warning_window: i32,
) -> i32 {
    if handle.is_null() {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        i32::from(rt.vesper_bell_begin(x, y, lamp_x, warning_window))
    }))
    .unwrap_or(-8)
}

/// Tick the authoritative Bell Below trial inside Rust.
/// Writes `[state, resonance, focus, remaining, guard_window(0/1), has_site(0/1)]` into `out_view_6`.
///
/// # Safety
/// `handle` and `out_view_6` must be valid.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_bell_tick_v2(
    handle: *mut EidolithRuntime,
    guard_pressed: u8,
    out_view_6: *mut i64,
) -> i32 {
    if handle.is_null() || out_view_6.is_null() {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        let v = rt.vesper_bell_tick(guard_pressed != 0);
        unsafe {
            *out_view_6.add(0) = i64::from(v.state);
            *out_view_6.add(1) = i64::from(v.resonance);
            *out_view_6.add(2) = i64::from(v.focus);
            *out_view_6.add(3) = v.remaining;
            *out_view_6.add(4) = i64::from(v.guard_window);
            *out_view_6.add(5) = i64::from(v.site.is_some());
        }
        v.state
    }))
    .unwrap_or(-8)
}

/// Cancel the active Bell Below trial inside Rust.
///
/// # Safety
/// `handle` must be null or a live `EidolithRuntime`.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_bell_cancel_v2(handle: *mut EidolithRuntime) {
    if !handle.is_null() {
        let _ = catch_unwind(AssertUnwindSafe(|| {
            let rt = unsafe { &mut *handle };
            rt.vesper_bell_cancel();
        }));
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::thread;

    #[test]
    fn encoder_refuses_unreadable_pose_before_touching_output() {
        let mut rt = EidolithRuntime::new(EngineConfig::default()).unwrap();
        rt.vesper_begin(52);
        let expected = rt.vesper_encode();
        let mut out = vec![0xab; expected.len()];
        let y = rt.vesper().y;
        rt.vesper_mut().y = y + 1.0;
        assert!(rt.vesper().blocked(rt.vesper().x, rt.vesper().y));
        assert_eq!(unsafe { eidolith_world_encode_v2(&mut rt, out.as_mut_ptr(), out.len()) }, -2);
        rt.vesper_mut().y = y;
        for vy in [f64::NAN, -0.31, 0.421] {
            rt.vesper_mut().vy = vy;
            assert_eq!(unsafe { eidolith_world_encode_v2(&mut rt, out.as_mut_ptr(), out.len()) }, -2);
        }
        assert!(out.iter().all(|&b| b == 0xab));
        rt.vesper_mut().vy = 0.0;
        assert_eq!(unsafe { eidolith_world_encode_v2(&mut rt, out.as_mut_ptr(), out.len()) }, expected.len() as i32);
        assert_eq!(expected, out);
    }

    #[test]
    fn taut_jump_exports_in_place_without_changing_live_momentum_or_the_reader() {
        use eidolith::{genesis::Size, vesper_world::*, worldforge::WorldKey};
        let key = WorldKey { seed: 52, size: Size::Tiny, id: [73; 16] };
        let world = VesperWorld::begin_forged_oath(key, [45; 16], 1, Default::default()).unwrap();
        let mut rt = EidolithRuntime::new(Default::default()).unwrap();
        let sid = rt.vesper_decode(&world.encode_save()).unwrap();
        for _ in 0..30 {
            rt.vesper_step_tick(0., false);
        }
        // Dig up one moss tile, use it as an overhead anchor, then jump
        // while moving away from the hook to load the line.
        let t = rt.vesper_step_tick(0., false).3 as u64;
        assert_eq!(rt.vesper_work_mine(sid, t, -26, -3), MINE_MINED);
        let t = rt.vesper_step_tick(0., false).3 as u64;
        assert_eq!(rt.vesper_place(sid, t, -24, -7, TILE_MOSS), PLACE_READY);
        let aim = (36 << 16) | (-100 & 65535);
        assert!(rt.road_use(sid, rt.vesper().wild_frame()[10] as u32, 259, aim));
        rt.vesper_step_tick(-1., false);
        rt.vesper_step_tick(-1., false);
        let (x, y, vy, clock, ..) = rt.vesper_step_tick(-1., true);
        assert!((-0.42..-0.30).contains(&vy));
        assert_eq!(rt.presentation_page(96)[20], 1);
        let mut out = vec![0xab; MAX_NATIVE_SAVE_LENGTH];
        let n = unsafe { eidolith_world_encode_v2(&mut rt, out.as_mut_ptr(), out.len()) };
        assert!(n > 0);
        let live = rt.vesper();
        assert_eq!((live.x, live.y, live.vy, live.clock_ticks), (x, y, vy, clock));
        let bytes = &mut out[..n as usize];
        let saved = VesperWorld::decode_save(bytes, sid + 1).unwrap();
        assert_eq!((saved.x, saved.y, saved.vy, saved.clock_ticks), (x, y, -0.30, clock));
        assert_eq!(saved.tile(-24, -7), TILE_MOSS);
        assert_eq!(saved.inventory, live.inventory);
        assert_eq!(saved.encode_save().as_slice(), &*bytes);

        // Even a correctly checksummed raw boost cannot enter via a save.
        let end = 38 + u32::from_be_bytes(bytes[34..38].try_into().unwrap()) as usize;
        bytes[38 + 32..38 + 40].copy_from_slice(&vy.to_be_bytes());
        let crc = crc32_ieee(&bytes[38..end - 4]);
        bytes[end - 4..end].copy_from_slice(&crc.to_be_bytes());
        let tail = bytes.len() - 4;
        let crc = crc32_ieee(&bytes[..tail]);
        bytes[tail..].copy_from_slice(&crc.to_be_bytes());
        assert_eq!(VesperWorld::decode_save(bytes, sid + 1).err(), Some("invalid pose in save"));

        // Only the simulation's bounded extra impulse may be discarded.
        rt.vesper_mut().vy = -0.42;
        assert_eq!(unsafe { eidolith_world_encode_v2(&mut rt, out.as_mut_ptr(), out.len()) }, n);
        assert_eq!(&out[..n as usize], saved.encode_save().as_slice());
        out.fill(0xab);
        for vy in [-0.420_001, 0.420_001, f64::NEG_INFINITY, f64::NAN] {
            rt.vesper_mut().vy = vy;
            assert_eq!(unsafe { eidolith_world_encode_v2(&mut rt, out.as_mut_ptr(), out.len()) }, -2);
        }
        rt.vesper_mut().vy = vy;
        rt.vesper_mut().y = y + 1.;
        assert_eq!(unsafe { eidolith_world_encode_v2(&mut rt, out.as_mut_ptr(), out.len()) }, -2);
        assert!(out.iter().all(|&b| b == 0xab));
    }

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
        for sound in (18..=27).chain([128, 167]) {
            assert_eq!(unsafe { eidolith_runtime_play_sound_v2(rt, sound, 5, 0.6, 2.0, 0.0) }, 0);
        }
        for sound in [11, 17, 28, 127, 168, 384] {
            assert_eq!(unsafe { eidolith_runtime_play_sound_v2(rt, sound, 5, 0.6, 2.0, 0.0) }, -2);
        }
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


/// Read (verb zero) or transact against the displayed session and journal revision.
/// # Safety
/// The caller exclusively owns a live handle and 28 writable, non-overlapping i32s.
#[no_mangle]
pub unsafe extern "C" fn eidolith_water_road_v1(
    handle: *mut EidolithRuntime, sid: u64, revision: u32, verb: i32, rune: i32,
    out: *mut i32, count: usize,
) -> i32 {
    if handle.is_null() || out.is_null() || count != 28 { return -1; }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &mut *handle };
        if sid == 0 || rt.vesper().world_session_id != sid { return -1; }
        let accepted = verb != 0 && rt.road_use(sid, revision, verb, rune);
        // WLD1 is a separate, read-only page. TRL1 keeps all 28 original words.
        let frame = if verb==0 && rune==eidolith::aion_host::AION {
            rt.aion_host(revision)
        } else if verb==0 && rune==0x52525431 {
            rt.presentation_page(revision as i32)
        } else if verb==0 && rune==0x574c4431 {
            rt.vesper().wild_frame()
        } else if verb==0 && rune==0x574c4631 {
            rt.vesper().wildlife_page(revision)
        } else { rt.vesper().field_frame() };
        unsafe { std::ptr::copy_nonoverlapping(frame.as_ptr(), out, frame.len()) };
        i32::from(accepted)
    })).unwrap_or(-8)
}

/// Batched single-call snapshot of active Leviathan v0.4.0 projectiles, boss segments,
/// ecosystem creatures, particles, and combat counters.
///
/// # Safety
/// `handle` must be a live `EidolithRuntime`; `out_ints` must be writable for `cap` elements.
#[no_mangle]
pub unsafe extern "C" fn eidolith_world_read_leviathan_frame_v2(
    handle: *const EidolithRuntime,
    out_ints: *mut i32,
    cap: usize,
) -> i32 {
    if handle.is_null() || out_ints.is_null() || cap < 8 {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let rt = unsafe { &*handle };
        let dst = unsafe { slice::from_raw_parts_mut(out_ints, cap.min(640)) };
        rt.vesper().read_leviathan_frame(dst) as i32
    }))
    .unwrap_or(-8)
}

#[test]
fn lev1_never_exposes_a_partial_record_or_writes_past_the_caller() {
    use eidolith::{genesis::Size, vesper_world::VesperWorld, worldforge::WorldKey};
    let key = WorldKey { seed: 50503, size: Size::Tiny, id: [4; 16] };
    let w = VesperWorld::begin_continental_versioned(key, 2, 7).unwrap();
    let mut rt = EidolithRuntime::new(EngineConfig::default()).unwrap();
    let sid = rt.vesper_decode(&w.encode_save()).unwrap();
    for _ in 0..30 { rt.vesper_step_tick(0.,false); }
    let revision = rt.vesper().wild_frame()[10] as u32;
    assert!(rt.road_use(sid, revision, 263, 60 << 16));
    let saved = rt.vesper_encode();
    unsafe {
        assert_eq!(eidolith_world_read_leviathan_frame_v2(&rt, std::ptr::null_mut(), 0), -1);
        for cap in [0,7,8,9,13,14,15,16,17,18,640,641] {
            let mut b = [-9;642];
            let n = eidolith_world_read_leviathan_frame_v2(&rt,b.as_mut_ptr(),cap);
            if cap < 8 { assert_eq!(n,-1); }
            else {
                assert_eq!(b[0],0x4c455631);
                assert_eq!(n,8+6*b[1]+3*b[2]+4*b[3]);
                assert!(n as usize <= cap);
                if cap >= 14 { assert_eq!(b[1],1); }
            }
            assert!(b[cap.min(640)..].iter().all(|&x|x == -9));
        }
    }
    assert_eq!(saved,rt.vesper_encode());
}

#[test]
fn wlf1_companion_poses_are_session_scoped_and_read_only() {
    use eidolith::{genesis::Size, vesper_world::VesperWorld, worldforge::WorldKey};
    let key = WorldKey { seed: 1963716225, size: Size::Tiny, id: [5; 16] };
    let fresh = VesperWorld::begin_continental_versioned(key, 4, 1).unwrap();
    let mut rt = EidolithRuntime::new(EngineConfig::default()).unwrap();
    let sid = rt.vesper_decode(&fresh.encode_save()).unwrap();
    for _ in 0..45 { rt.vesper_step_tick(0., false); }
    let saved = rt.vesper_encode();
    let mut page = [0i32; 28];
    let mut count = 0;
    let query = 0x574c4631;
    unsafe {
        let ptr = page.as_mut_ptr();
        assert_eq!(eidolith_water_road_v1(&mut rt, sid, 0, 0, query, ptr, 27), -1);
        for index in 0..5 {
            assert_eq!(eidolith_water_road_v1(&mut rt, sid, index, 0, query, ptr, 28), 0);
            assert_eq!(page, rt.vesper().wildlife_page(index));
            count += page[1..].chunks_exact(9).filter(|r| r[0] > 0).count();
        }
        assert!((2..=15).contains(&count));
        assert_eq!(saved, rt.vesper_encode());
        let reopened = rt.vesper_decode(&saved).unwrap();
        assert_eq!(eidolith_water_road_v1(&mut rt, sid, 0, 0, query, ptr, 28), -1);
        assert_eq!(eidolith_water_road_v1(&mut rt, reopened, 5, 0, query, ptr, 28), 0);
        assert_eq!(page, [0; 28]);
    }
}

#[test]
fn road_packet_is_bounded_and_session_scoped() {
    let mut rt = EidolithRuntime::new(EngineConfig::default()).unwrap();
    let sid = rt.vesper_begin(8);
    for _ in 0..12 { rt.vesper_step_tick(0.,false); }
    let mut packet = [0i32;28];
    let ptr = packet.as_mut_ptr();
    unsafe {
        assert_eq!(eidolith_water_road_v1(&mut rt,sid,0,1,0,ptr,27),-1);
        assert_eq!(eidolith_water_road_v1(&mut rt,sid,0,1,0,ptr,28),1);
        assert_eq!(packet[3],6);
        assert_eq!(eidolith_water_road_v1(&mut rt,sid,0,1,0,ptr,28),0);
        let saved=rt.vesper_encode();
        let reopened=rt.vesper_decode(&saved).unwrap();
        assert_ne!(sid,reopened);
        assert_eq!(eidolith_water_road_v1(&mut rt,sid,1,1,0,ptr,28),-1);
        assert_eq!(eidolith_water_road_v1(&mut rt,reopened,0,0,0,ptr,28),0);
        assert_eq!(packet[3],6);
        assert_eq!(packet[4],1);
    }
}

#[cfg(test)]
mod continental_creation_contract {
    use super::eidolith_world_create_continental_save_v1;
    use eidolith::vesper_world::VesperWorld;

    #[test]
    fn detached_continental_creation_pins_profile_seed_size_and_id() {
        let mut bytes = [0u8; 8192];
        let len = unsafe {
            eidolith_world_create_continental_save_v1(-17, 81, 82, 6, bytes.as_mut_ptr(), bytes.len())
        };
        assert!(len > 0);
        let world = VesperWorld::decode_save(&bytes[..len as usize], 5).unwrap();
        assert_eq!(world.terrain_version(), 2);
        assert!(world.world_plan().is_some());
        let key = world.continental_key().unwrap();
        assert_eq!(key.seed, -17);
        assert_eq!(key.size, eidolith::genesis::Size::Titanic);
        assert_eq!(&key.id[..8], &81u64.to_be_bytes());
        assert_eq!(&key.id[8..], &82u64.to_be_bytes());

        let mut short = [0xa5u8; 16];
        assert_eq!(unsafe {
            eidolith_world_create_continental_save_v1(1, 1, 1, 0, short.as_mut_ptr(), short.len())
        }, -2);
        assert_eq!(short, [0xa5; 16]);
        assert_eq!(unsafe {
            eidolith_world_create_continental_save_v1(1, 0, 0, 0, short.as_mut_ptr(), short.len())
        }, -1);
    }
}

// Difficulty is a world policy. Choosing it must never grant a Chime, a
// corruption-specific reward, or an encounter before paying for the tool.
#[cfg(test)]
mod creation_policy {
    use super::eidolith_world_create_continental_save_v2;
    use eidolith::vesper_world::VesperWorld;

    #[test]
    fn oath_is_explicit_at_every_difficulty_before_any_chime() {
        use super::eidolith_world_create_oath_v1;
        for level in 0..=2 {
            let mut bytes=[0u8;8192];
            for (hi,lo) in [(0,0),(15,4)] {
                assert_eq!(unsafe{eidolith_world_create_oath_v1(
                    40101,15,4,0,level,hi,lo,bytes.as_mut_ptr(),bytes.len()
                )},-1);
            }
            let n=unsafe{eidolith_world_create_oath_v1(
                40101,15,4,0,level,u64::MAX,5,bytes.as_mut_ptr(),bytes.len()
            )};
            assert!(n>0);
            let mut w=VesperWorld::decode_save(&bytes[..n as usize],9).unwrap();
            assert_eq!(w.encode_save(),bytes[..n as usize]);
            assert_eq!(&w.roots_frame(31)[1..6],&[1,-1,-1,0,5]);
            assert_eq!(w.wild.tools,0);
            assert_eq!(w.wild.history.as_ref().map_or(1,|h|h.difficulty() as u32),level);
            w.hearth_damage(100);
            let mut dead=VesperWorld::decode_save(&w.encode_save(),10).unwrap();
            assert_eq!(dead.roots_frame(31)[1],2);
            let rev=dead.roots_frame(3)[1] as u32;
            assert!(!dead.roots_use(10,rev,160));
            assert!(dead.roots_use(10,rev,168));
            assert_eq!(dead.roots_frame(31)[1],3);
            assert_eq!(dead.wild.tools,0);
            assert_eq!(dead.inventory,[0;6]);
            assert_eq!(dead.wild.history.as_ref().map_or(1,|h|h.difficulty() as u32),level);
        }
    }

    #[test]
    fn permanent_death_survives_every_modern_factory_size_and_difficulty() {
        use super::{eidolith_world_create_overdrive_v1, eidolith_world_create_unified_v1,
                    eidolith_world_create_watershed_v1};
        use eidolith::worldforge::watershed::{VERSION, COSMO_RIVER, UNIFIED};

        for profile in [UNIFIED, COSMO_RIVER, VERSION] {
            let factory = match profile {
                UNIFIED => eidolith_world_create_unified_v1,
                COSMO_RIVER => eidolith_world_create_overdrive_v1,
                _ => eidolith_world_create_watershed_v1,
            };
            let mut buf=[0xa5;8192];
            for (sworn,hi,lo) in [(1,0,0),(1,15,4),(0,0,5),(2,7,8)] {
                assert_eq!(unsafe {factory(142,15,4,2,1,sworn,hi,lo,buf.as_mut_ptr(),buf.len())},-1);
                assert_eq!(buf,[0xa5;8192]);
            }
            for size in 0..7 {
                for difficulty in 0..=2 {
                    let n=unsafe {factory(142,15,4,size,difficulty,1,u64::MAX,5,buf.as_mut_ptr(),buf.len())};
                    assert!(n>0,"profile={profile} size={size} difficulty={difficulty} returned {n}");
                    let save=&buf[..n as usize];
                    assert_eq!(&save[6..8],&profile.to_be_bytes());
                    let mut living=VesperWorld::decode_save(save,9).expect("reopen the bound world");
                    assert_eq!(save,living.encode_save());
                    assert_eq!(&living.roots_frame(31)[1..10],&[1,-1,-1,0,5,0,15,0,4]);
                    assert_eq!(living.wild.history.as_ref().map_or(1,|h|h.difficulty() as u32),difficulty);
                    if profile==UNIFIED {
                        assert_eq!(&living.roots_frame(98)[0..2],&[0x57415931,0]);
                    }
                    living.hearth_damage(100);
                    let mut fallen=VesperWorld::decode_save(&living.encode_save(),10).unwrap();
                    assert_eq!(fallen.roots_frame(31)[1],2);
                    let revision=fallen.roots_frame(3)[1] as u32;
                    assert!(!fallen.roots_use(10,revision,160));
                    assert!(fallen.roots_use(10,revision,168));
                    let heir=VesperWorld::decode_save(&fallen.encode_save(),11).unwrap();
                    assert_eq!(&heir.roots_frame(31)[1..10],&[3,-1,-1,0,5,0,15,0,4]);
                    assert_eq!(heir.roots_frame(98),living.roots_frame(98));
                }
            }
        }
    }

    #[test]
    fn initial_combat_rules_are_explicit_and_do_not_unlock_progress() {
        for difficulty in 0..=3 {
            let mut bytes=[0u8;8192];
            let n=unsafe{eidolith_world_create_continental_save_v2(
                40101,15,4,0,difficulty,bytes.as_mut_ptr(),bytes.len()
            )};
            if difficulty==3 {
                assert_eq!(n,-1);
                continue;
            }
            let w=VesperWorld::decode_save(&bytes[..n as usize],9).unwrap();
            let state=w.wild_frame();
            assert_eq!(w.roots_frame(31)[1],0);
            assert_eq!(w.wild.tools,0);
            assert!(!state[8..10].contains(&83));
            assert_eq!(state[23],0);
            assert_eq!(w.wild.history.as_ref().map_or(1,|h|h.difficulty() as u32),difficulty);
            assert_eq!(w.encode_save(),bytes[..n as usize]);
        }
    }
}
