// SPDX-License-Identifier: Apache-2.0
// NEXUS Android JNI + LUMEN Direct Vulkan + RESONANCE AAudio host bridge for EIDOLITH.
//
// Ownership contract:
//  - EidolithRuntime* and DirectVulkanRenderer are owned exclusively by the Android main/UI thread.
//  - EidolithAudioStream* is extracted ONCE via eidolith_runtime_take_audio_stream_v2
//    and owned exclusively by the real-time AAudio data callback thread.
//  - nativeDestroy stops and closes AAudioStream and detaches Vulkan surface BEFORE
//    destroying EidolithAudioStream and EidolithRuntime.

#include <aaudio/AAudio.h>
#include <android/log.h>
#include <android/native_window_jni.h>
#include <jni.h>
#include "eidolith_owners.hpp"

#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>

#include "eidolith_lumen_font.hpp"
#include "eidolith_lumen_input.hpp"
#include "eidolith_lumen_vk.hpp"

#define EIDOLITH_LOG_TAG "EIDOLITH-NEXUS"

extern "C" {

struct EidolithRuntime;
struct EidolithAudioStream;

struct EidolithRuntimeConfigV2 {
    uint32_t abi_version;
    uint32_t struct_size;
    uint64_t seed;
    uint32_t world_preset;
    uint32_t max_resident_chunks;
    uint32_t display_hz;
    uint32_t sim_tick_hz;
    uint32_t frame_arena_bytes;
    float sample_rate_hz;
};

struct EidolithRuntimeStepInputV2 {
    uint32_t abi_version;
    uint32_t struct_size;
    uint64_t timestamp_us;
    uint32_t display_hz;
    uint8_t thermal_severity;
    uint8_t audio_focus;
    uint8_t jump_pressed;
    uint8_t jump_held;
    uint8_t fold_transition;
    uint8_t reserved[3];
    float move_x;
    float move_y;
};

struct EidolithRuntimeStepOutputV2 {
    uint32_t abi_version;
    uint32_t struct_size;
    uint32_t sim_ticks_run;
    uint32_t cpu_duration_us;
    uint64_t aegis_overhead_ns;
    uint32_t resident_chunks;
    float quality_scale;
    float render_alpha;
    uint8_t over_budget;
    uint8_t reserved[3];
    int64_t player_anchor_x;
    int64_t player_anchor_y;
};

EidolithRuntime* eidolith_runtime_create_v2(const EidolithRuntimeConfigV2* config);
EidolithAudioStream* eidolith_runtime_take_audio_stream_v2(EidolithRuntime* handle);
int32_t eidolith_runtime_set_audio_paused_v2(EidolithRuntime* handle, uint8_t paused);
void eidolith_runtime_destroy_v2(EidolithRuntime* handle);
int32_t eidolith_audio_stream_render_v2(EidolithAudioStream* stream, float* out_stereo, size_t frames);
void eidolith_audio_stream_destroy_v2(EidolithAudioStream* stream);
int32_t eidolith_runtime_step_v2(
    EidolithRuntime* handle,
    const EidolithRuntimeStepInputV2* input,
    EidolithRuntimeStepOutputV2* output);
int32_t eidolith_runtime_export_sentinel_json_v2(
    EidolithRuntime* handle,
    uint8_t* out_buf,
    size_t out_cap);
int32_t eidolith_runtime_sync_world_v2(
    EidolithRuntime* handle,
    uint64_t seed,
    int64_t player_x,
    int64_t player_y,
    uint64_t hp,
    uint64_t inv_count);
int64_t eidolith_runtime_apply_tile_edit_v2(
    EidolithRuntime* handle,
    int64_t tile_x,
    int64_t tile_y,
    uint16_t new_material,
    float player_x,
    float player_y);
int64_t eidolith_runtime_apply_tile_edit_event_v2(
    EidolithRuntime* handle,
    uint64_t event_id,
    int64_t tile_x,
    int64_t tile_y,
    uint16_t new_material,
    float player_x,
    float player_y);
uint64_t eidolith_runtime_begin_world_session_v2(
    EidolithRuntime* handle,
    uint64_t seed);
int32_t eidolith_runtime_set_qa_reject_edits_v2(
    EidolithRuntime* handle,
    uint8_t reject);
int64_t eidolith_runtime_authorize_tile_edit_v2(
    EidolithRuntime* handle,
    uint64_t session_id,
    uint64_t event_id,
    int64_t tile_x,
    int64_t tile_y,
    uint16_t new_material,
    float player_x,
    float player_y);
int32_t eidolith_runtime_step_authoritative_body_v2(
    EidolithRuntime* handle,
    double x,
    double y,
    double vy,
    uint8_t jump_held,
    double move_axis,
    uint8_t jump_pressed,
    uint32_t solid_mask_5x5,
    double* out_state);
int32_t eidolith_runtime_play_sound_v2(
    EidolithRuntime* handle,
    uint32_t sound_id,
    uint8_t priority,
    float gain,
    float dx,
    float dy);
int32_t eidolith_runtime_set_audio_volumes_v2(
    EidolithRuntime* handle,
    uint8_t master,
    uint8_t music,
    uint8_t ambience,
    uint8_t sfx,
    uint8_t muted);
int32_t eidolith_runtime_set_audio_mix_v2(
    EidolithRuntime*, uint8_t, uint8_t, uint8_t, uint8_t, uint8_t, uint8_t);
int32_t eidolith_runtime_set_music_state_v2(
    EidolithRuntime* handle,
    uint8_t track_id,
    uint8_t target_gain_pct);
int32_t eidolith_runtime_set_ambience_state_v2(
    EidolithRuntime* handle,
    uint8_t biome_id,
    uint8_t rain_pct,
    uint8_t underground,
    uint8_t target_gain_pct);
int32_t eidolith_runtime_set_gpu_duration_us_v2(
    EidolithRuntime* handle,
    uint8_t has_sample,
    uint64_t gpu_us);

uint64_t eidolith_world_begin_v2(EidolithRuntime* handle, int64_t seed);
int32_t eidolith_world_create_continental_save_v2(int64_t, uint64_t, uint64_t, uint32_t, uint32_t, uint8_t*, size_t);
int32_t eidolith_world_create_overdrive_v1(int64_t, uint64_t, uint64_t, uint32_t, uint32_t, uint32_t, uint64_t, uint64_t, uint8_t*, size_t);
int32_t eidolith_forge_preview_v1(int64_t, uint32_t, const int32_t*, size_t, int32_t*, size_t);
int32_t eidolith_forge_create_v1(int64_t, uint64_t, uint64_t, uint32_t, uint32_t, uint32_t,
    uint64_t, uint64_t, const int32_t*, size_t, uint8_t*, size_t);
int32_t eidolith_forge_create_v2(int64_t, uint64_t, uint64_t, uint32_t, uint32_t, uint32_t,
    uint64_t, uint64_t, uint32_t, const int32_t*, size_t, uint8_t*, size_t);
int32_t eidolith_forge_affliction_v1(int64_t, uint32_t);
int32_t eidolith_world_create_unified_v1(int64_t, uint64_t, uint64_t, uint32_t, uint32_t, uint32_t, uint64_t, uint64_t, uint8_t*, size_t);
int32_t eidolith_world_create_watershed_v1(int64_t, uint64_t, uint64_t, uint32_t, uint32_t, uint32_t, uint64_t, uint64_t, uint8_t*, size_t);
int32_t eidolith_world_create_oath_v1(int64_t, uint64_t, uint64_t, uint32_t, uint32_t, uint64_t, uint64_t, uint8_t*, size_t);
int32_t eidolith_world_profile_v1(const EidolithRuntime*);
int32_t eidolith_world_terrain_query_v1(const EidolithRuntime*, int32_t, int32_t, uint8_t);
uint64_t eidolith_world_decode_v2(EidolithRuntime* handle, const uint8_t* bytes, size_t len);
int32_t vesperwake_archive_allowed_v1(const uint8_t* bytes, size_t len, uint64_t high, uint64_t low);
int32_t eidolith_world_encode_v2(EidolithRuntime* handle, uint8_t* out_buf, size_t out_cap);
int32_t eidolith_world_step_tick_v2(
    EidolithRuntime* handle,
    double move_axis,
    uint8_t jump_pressed,
    double* out_pose_3,
    int64_t* out_meta_3);
int32_t eidolith_world_work_mine_v2(
    EidolithRuntime* handle,
    uint64_t session_id,
    uint64_t event_id,
    int32_t tx,
    int32_t ty);
int32_t eidolith_world_place_v2(
    EidolithRuntime* handle,
    uint64_t session_id,
    uint64_t event_id,
    int32_t tx,
    int32_t ty,
    uint8_t tile);
int32_t eidolith_water_road_v1(EidolithRuntime*, uint64_t, uint32_t, int32_t, int32_t, int32_t*, size_t);
int32_t eidolith_world_craft_v2(EidolithRuntime* handle, uint32_t recipe_id, int32_t amount);
int32_t eidolith_world_mineral_state_v1(const EidolithRuntime* handle, int32_t* out_state_4);
int32_t eidolith_world_craft_pick_v2(EidolithRuntime* handle);
int32_t eidolith_world_build_camp_v2(EidolithRuntime* handle, int32_t x0, int32_t y0);
int32_t eidolith_world_build_switchback_v2(EidolithRuntime* handle, int32_t x0, int32_t y0, int32_t dir);
int32_t eidolith_world_pilot_cut_v2(EidolithRuntime* handle, int32_t tx, int32_t ty, int32_t dir);
int32_t eidolith_world_spend_lumen_v2(EidolithRuntime* handle);
int32_t eidolith_world_read_snapshot_v2(
    EidolithRuntime* handle,
    double* out_pose_3,
    int32_t* out_inv_6,
    int64_t* out_meta_4);
#ifdef VESPER_HORIZON_COMPARISON
int32_t eidolith_horizon_view_stats_v1(EidolithRuntime*, uint64_t*, size_t);
#endif
int32_t eidolith_river_view_stats_v1(EidolithRuntime*, uint64_t*, size_t);
int32_t eidolith_world_glow_counts_v1(EidolithRuntime*, uint64_t*, size_t);
int32_t eidolith_world_sample_lit_v2(EidolithRuntime*, int32_t, int32_t, size_t, size_t, uint8_t*);
int32_t eidolith_world_sample_viewport_v2(
    EidolithRuntime* handle,
    int32_t left,
    int32_t top,
    size_t cols,
    size_t rows,
    uint8_t* out_cells);
int32_t eidolith_world_bell_begin_v2(
    EidolithRuntime* handle,
    int32_t x,
    int32_t y,
    int32_t lamp_x,
    int32_t warning_window);
int32_t eidolith_world_bell_tick_v2(
    EidolithRuntime* handle,
    uint8_t guard_pressed,
    int64_t* out_view_6);
void eidolith_world_bell_cancel_v2(EidolithRuntime* handle);
int32_t eidolith_world_read_leviathan_frame_v2(const EidolithRuntime* handle, int32_t* out_ints, size_t cap);

} // extern "C"

namespace {

constexpr uint32_t kAbiVersionV2 = 2;

struct AudioCallbackCtx {
    EidolithAudioStream* audio_stream{nullptr};
    std::atomic<uint64_t> callbacks{0};
};

struct NexusHost {
    RIVER_ACCOUNT("nexus")
    // One bounded staging buffer per host. Never borrow it across unlock.
    uint8_t river_window[2*16384]{};
    std::mutex runtime_mu{};
    std::atomic<uint64_t> display_deferrals{0};
    EidolithRuntime* runtime{nullptr};
    AudioCallbackCtx audio_ctx{};
    AAudioStream* aaudio{nullptr};
    bool audio_active{false};
    eidolith::lumen::DirectVulkanRenderer vulkan{};
    uint64_t tile_edits{0};
    uint64_t edit_event_seq{0};
    uint64_t sound_events{0};
    std::atomic<uint8_t> lifecycle_state{0};
    std::atomic<int64_t> last_jni_copy_us{0};
    std::atomic<uint64_t> jni_bytes_copied{0};
    std::atomic<uint64_t> jni_terrain_bytes{0};
    std::atomic<uint64_t> jni_light_bytes{0};
    std::atomic<uint64_t> jni_bg_quad_bytes{0};
    std::atomic<uint64_t> jni_fg_quad_bytes{0};
    std::atomic<uint64_t> jni_terrain_skips{0};
    std::atomic<uint64_t> jni_light_skips{0};
};

// Real-time AAudio callback: zero alloc, zero JNI, zero lock.
aaudio_data_callback_result_t onAudioData(
    AAudioStream* /*stream*/,
    void* user_data,
    void* audio_data,
    int32_t num_frames) {
    if (!user_data || !audio_data || num_frames <= 0) {
        return AAUDIO_CALLBACK_RESULT_CONTINUE;
    }
    auto* ctx = static_cast<AudioCallbackCtx*>(user_data);
    if (ctx->audio_stream) {
        eidolith_audio_stream_render_v2(
            ctx->audio_stream,
            static_cast<float*>(audio_data),
            static_cast<size_t>(num_frames));
        ctx->callbacks.fetch_add(1, std::memory_order_relaxed);
    }
    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}

void openAudioOutput(NexusHost* host, int32_t requested_rate_hz) {
    if (!host->audio_ctx.audio_stream) return;
    AAudioStreamBuilder* builder = nullptr;
    if (AAudio_createStreamBuilder(&builder) != AAUDIO_OK || !builder) return;

    AAudioStreamBuilder_setDirection(builder, AAUDIO_DIRECTION_OUTPUT);
    AAudioStreamBuilder_setPerformanceMode(builder, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
    AAudioStreamBuilder_setSharingMode(builder, AAUDIO_SHARING_MODE_SHARED);
    AAudioStreamBuilder_setFormat(builder, AAUDIO_FORMAT_PCM_FLOAT);
    AAudioStreamBuilder_setChannelCount(builder, 2);
    AAudioStreamBuilder_setSampleRate(builder, requested_rate_hz > 0 ? requested_rate_hz : 48000);
    AAudioStreamBuilder_setDataCallback(builder, onAudioData, &host->audio_ctx);

    AAudioStream* stream = nullptr;
    const aaudio_result_t res = AAudioStreamBuilder_openStream(builder, &stream);
    AAudioStreamBuilder_delete(builder);
    if (res == AAUDIO_OK && stream) {
        host->aaudio = stream;
        if (AAudioStream_requestStart(stream) == AAUDIO_OK) {
            host->audio_active = true;
            __android_log_print(ANDROID_LOG_INFO, EIDOLITH_LOG_TAG, "AAudio RESONANCE stream active");
        }
    } else {
        __android_log_print(ANDROID_LOG_WARN, EIDOLITH_LOG_TAG, "AAudio open failed (%d); audio muted", res);
    }
}

void closeAudioOutput(NexusHost* host) {
    if (host->aaudio) {
        AAudioStream_requestStop(host->aaudio);
        AAudioStream_close(host->aaudio);
        host->aaudio = nullptr;
        host->audio_active = false;
    }
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeCreate(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong seed,
    jint world_preset,
    jint display_hz,
    jint sample_rate_hz) {
    EidolithRuntimeConfigV2 cfg{};
    cfg.abi_version = kAbiVersionV2;
    cfg.struct_size = static_cast<uint32_t>(sizeof(EidolithRuntimeConfigV2));
    cfg.seed = static_cast<uint64_t>(seed);
    cfg.world_preset = static_cast<uint32_t>(world_preset < 0 ? 2 : world_preset);
    cfg.max_resident_chunks = 32;
    cfg.display_hz = static_cast<uint32_t>(display_hz > 0 ? display_hz : 60);
    cfg.sim_tick_hz = 60;
    cfg.frame_arena_bytes = 64u * 1024u;
    cfg.sample_rate_hz = static_cast<float>(sample_rate_hz > 0 ? sample_rate_hz : 48000);

    auto host = std::make_unique<NexusHost>();
    host->runtime = eidolith_runtime_create_v2(&cfg);
    if (!host->runtime) return 0;
    RIVER_HOST("runtime-created");
    host->audio_ctx.audio_stream = eidolith_runtime_take_audio_stream_v2(host->runtime);
    openAudioOutput(host.get(), sample_rate_hz);
    RIVER_HOST("audio-open",host->audio_active);
    return reinterpret_cast<jlong>(host.release());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeStep(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle,
    jlong timestamp_us,
    jint display_hz,
    jint thermal_severity,
    jint audio_focus,
    jfloat move_x,
    jfloat move_y,
    jboolean jump_pressed,
    jboolean jump_held,
    jboolean fold_transition,
    jboolean display_only) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return JNI_FALSE;

    EidolithRuntimeStepInputV2 inp{};
    inp.abi_version = kAbiVersionV2;
    inp.struct_size = static_cast<uint32_t>(sizeof(EidolithRuntimeStepInputV2));
    inp.timestamp_us = static_cast<uint64_t>(timestamp_us < 0 ? 0 : timestamp_us);
    inp.display_hz = static_cast<uint32_t>(display_hz > 0 ? display_hz : 60);
    inp.thermal_severity = static_cast<uint8_t>(thermal_severity < 0 ? 0 : thermal_severity);
    inp.audio_focus = static_cast<uint8_t>(audio_focus < 0 ? 0 : audio_focus);
    inp.jump_pressed = jump_pressed ? 1 : 0;
    inp.jump_held = jump_held ? 1 : 0;
    inp.fold_transition = fold_transition ? 1 : 0;
    inp.reserved[0] = host->lifecycle_state.load(std::memory_order_relaxed);
    inp.move_x = move_x;
    inp.move_y = move_y;

    EidolithRuntimeStepOutputV2 out{};
    // Only the pacing sample from a running, worker-owned VesperWorld
    // may yield. World input, edits and saves never use this path.
    // The next sample carries fresh absolute time and thermal state.
    std::unique_lock<std::mutex> lock(host->runtime_mu, std::defer_lock);
    if (display_only && !fold_transition && !jump_pressed && audio_focus == 0) {
        if (!lock.try_lock()) {
            host->display_deferrals.fetch_add(1, std::memory_order_relaxed);
            return JNI_FALSE;
        }
    } else {
        lock.lock();
    }
    const int64_t gpu_us = host->vulkan.lastGpuPassUs();
    eidolith_runtime_set_gpu_duration_us_v2(
        host->runtime,
        gpu_us >= 0 ? 1 : 0,
        gpu_us >= 0 ? static_cast<uint64_t>(gpu_us) : 0ULL);
    return eidolith_runtime_step_v2(host->runtime, &inp, &out) == 0 ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeSetLifecycleState(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle,
    jint state) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host) return;
    host->lifecycle_state.store(static_cast<uint8_t>(state < 0 ? 0 : (state > 5 ? 5 : state)), std::memory_order_relaxed);
}

extern "C" JNIEXPORT void JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeSetPaused(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle,
    jboolean paused) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return;
    {
        std::lock_guard<std::mutex> lock(host->runtime_mu);
        eidolith_runtime_set_audio_paused_v2(host->runtime, paused ? 1 : 0);
    }
    host->vulkan.setPaused(paused);
    if (host->aaudio) {
        if (paused) AAudioStream_requestPause(host->aaudio);
        else AAudioStream_requestStart(host->aaudio);
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeAttachSurface(
    JNIEnv* env,
    jclass /*clazz*/,
    jlong handle,
    jobject surface,
    jint width,
    jint height) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !surface) return JNI_FALSE;
    ANativeWindow* window = ANativeWindow_fromSurface(env, surface);
    if (!window) return JNI_FALSE;
    const bool ok = host->vulkan.attachSurface(window, width, height);
    ANativeWindow_release(window); // attachSurface holds its own acquire ref
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeResizeSurface(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle,
    jint width,
    jint height) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host) return JNI_FALSE;
    return host->vulkan.resize(width, height) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeRetireGraphics(
    JNIEnv*, jclass, jlong handle) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (host) host->vulkan.beginRetirement();
}

extern "C" JNIEXPORT void JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeDetachSurface(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host) return;
    host->vulkan.detachSurface();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeUploadTerrainAtlas(
    JNIEnv* env,
    jclass /*clazz*/,
    jlong handle,
    jint width,
    jint height,
    jbyteArray rgba) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !rgba) return JNI_FALSE;
    const jsize len = env->GetArrayLength(rgba);
    jbyte* ptr = env->GetByteArrayElements(rgba, nullptr);
    if (!ptr) return JNI_FALSE;
    const bool ok = host->vulkan.uploadTerrainAtlas(
        width, height, reinterpret_cast<const uint8_t*>(ptr), static_cast<int32_t>(len));
    env->ReleaseByteArrayElements(rgba, ptr, JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeUploadSurveyorAtlas(
    JNIEnv* env,
    jclass /*clazz*/,
    jlong handle,
    jint width,
    jint height,
    jbyteArray rgba) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !rgba) return JNI_FALSE;
    const jsize len = env->GetArrayLength(rgba);
    jbyte* ptr = env->GetByteArrayElements(rgba, nullptr);
    if (!ptr) return JNI_FALSE;
    const bool ok = host->vulkan.uploadSurveyorAtlas(
        width, height, reinterpret_cast<const uint8_t*>(ptr), static_cast<int32_t>(len));
    env->ReleaseByteArrayElements(rgba, ptr, JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeUploadSceneAtlas(
    JNIEnv* env,
    jclass /*clazz*/,
    jlong handle,
    jbyteArray rgba) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !rgba) return JNI_FALSE;
    const jsize len = env->GetArrayLength(rgba);
    if (len != 512 * 512 * 4) return JNI_FALSE;
    jbyte* ptr = env->GetByteArrayElements(rgba, nullptr);
    if (!ptr) return JNI_FALSE;
    const bool ok = host->vulkan.uploadSceneAtlas(
        reinterpret_cast<const uint8_t*>(ptr), static_cast<int32_t>(len));
    env->ReleaseByteArrayElements(rgba, ptr, JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeUploadUiAtlas(
    JNIEnv* env,
    jclass /*clazz*/,
    jlong handle,
    jint width,
    jint height,
    jbyteArray rgba) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !rgba) return JNI_FALSE;
    const jsize len = env->GetArrayLength(rgba);
    jbyte* ptr = env->GetByteArrayElements(rgba, nullptr);
    if (!ptr) return JNI_FALSE;
    const bool ok = host->vulkan.uploadUiAtlas(
        width, height, reinterpret_cast<const uint8_t*>(ptr), static_cast<int32_t>(len));
    env->ReleaseByteArrayElements(rgba, ptr, JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeUploadNativeFontAtlas(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host) return JNI_FALSE;
    const std::vector<uint8_t> rgba = eidolith::lumen::font::rasterizeAtlasRgba();
    const bool ok = host->vulkan.uploadUiAtlas(
        eidolith::lumen::font::kAtlasSize,
        eidolith::lumen::font::kAtlasSize,
        rgba.data(),
        static_cast<int32_t>(rgba.size()));
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeIsAudioActive(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    return (host && host->audio_active) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeRenderVulkanFrame(
    JNIEnv* env,
    jclass /*clazz*/,
    jlong handle,
    jint cols,
    jint rows,
    jshortArray terrain_ids,
    jbyteArray light_levels,
    jfloat origin_x,
    jfloat origin_y,
    jfloat tile_pitch_px,
    jint view_w,
    jint view_h,
    jint sky_top_argb,
    jint sky_horizon_argb,
    jfloat daylight,
    jfloatArray bg_floats,
    jintArray bg_flags,
    jint bg_count,
    jfloatArray fg_floats,
    jintArray fg_flags,
    jint fg_count,
    jboolean terrain_dirty,
    jboolean lights_dirty) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host) return JNI_FALSE;
    const auto valid_overlay = [env](jfloatArray floats, jintArray flags, jint count) {
        const jsize float_count = count > 0 && floats ? env->GetArrayLength(floats) : 0;
        const jsize flag_count = count > 0 && flags ? env->GetArrayLength(flags) : 0;
        return eidolith::lumen::validOverlayPlane(count, float_count, flag_count);
    };
    if (!valid_overlay(bg_floats, bg_flags, bg_count)
        || !valid_overlay(fg_floats, fg_flags, fg_count)) return JNI_FALSE;

    // Inspect both planes under the same mailbox lock. A fresh pair bypasses
    // the query. renderFrame still rechecks validity when it takes ownership.
    const bool fresh = terrain_dirty == JNI_TRUE && lights_dirty == JNI_TRUE;
    const auto cached = fresh ? eidolith::lumen::DirectVulkanRenderer::CachedLayers{}
                              : host->vulkan.cachedLayers(cols, rows);
    const bool need_terrain = terrain_dirty == JNI_TRUE || !cached.terrain;
    const bool need_lights = lights_dirty == JNI_TRUE || !cached.light;
    if ((need_terrain && !terrain_ids) || (need_lights && !light_levels)) return JNI_FALSE;

    const jsize id_len = (need_terrain && terrain_ids) ? env->GetArrayLength(terrain_ids) : 0;
    const jsize light_len = (need_lights && light_levels) ? env->GetArrayLength(light_levels) : 0;
    jshort* id_ptr = (need_terrain && terrain_ids) ? env->GetShortArrayElements(terrain_ids, nullptr) : nullptr;
    if (need_terrain && !id_ptr) return JNI_FALSE;
    jbyte* light_ptr = (need_lights && light_levels) ? env->GetByteArrayElements(light_levels, nullptr) : nullptr;
    if (need_lights && !light_ptr) {
        if (id_ptr) env->ReleaseShortArrayElements(terrain_ids, id_ptr, JNI_ABORT);
        return JNI_FALSE;
    }
    jfloat* bg_fp = (bg_floats && bg_count > 0) ? env->GetFloatArrayElements(bg_floats, nullptr) : nullptr;
    jint* bg_ip = (bg_flags && bg_count > 0) ? env->GetIntArrayElements(bg_flags, nullptr) : nullptr;
    jfloat* fg_fp = (fg_floats && fg_count > 0) ? env->GetFloatArrayElements(fg_floats, nullptr) : nullptr;
    jint* fg_ip = (fg_flags && fg_count > 0) ? env->GetIntArrayElements(fg_flags, nullptr) : nullptr;
    const jint safe_bg = (bg_fp && bg_ip) ? bg_count : 0;
    const jint safe_fg = (fg_fp && fg_ip) ? fg_count : 0;

    const auto t0 = std::chrono::steady_clock::now();
    const bool ok = host->vulkan.renderFrame(
        cols, rows,
        reinterpret_cast<const int16_t*>(id_ptr), static_cast<int32_t>(id_len),
        reinterpret_cast<const uint8_t*>(light_ptr), static_cast<int32_t>(light_len),
        origin_x, origin_y, tile_pitch_px, view_w, view_h,
        sky_top_argb, sky_horizon_argb, daylight,
        reinterpret_cast<const float*>(bg_fp), reinterpret_cast<const int32_t*>(bg_ip), safe_bg,
        reinterpret_cast<const float*>(fg_fp), reinterpret_cast<const int32_t*>(fg_ip), safe_fg,
        need_terrain, need_lights);
    const int64_t copy_us = static_cast<int64_t>(
        std::chrono::duration_cast<std::chrono::microseconds>(
            std::chrono::steady_clock::now() - t0).count());
    const uint64_t t_bytes = static_cast<uint64_t>(id_len) * sizeof(int16_t);
    const uint64_t l_bytes = static_cast<uint64_t>(light_len);
    const uint64_t bg_bytes = static_cast<uint64_t>(safe_bg) * (16u * sizeof(float) + sizeof(int32_t));
    const uint64_t fg_bytes = static_cast<uint64_t>(safe_fg) * (16u * sizeof(float) + sizeof(int32_t));
    host->last_jni_copy_us.store(copy_us, std::memory_order_relaxed);
    host->jni_bytes_copied.fetch_add(t_bytes + l_bytes + bg_bytes + fg_bytes, std::memory_order_relaxed);
    if (need_terrain) host->jni_terrain_bytes.fetch_add(t_bytes, std::memory_order_relaxed);
    else host->jni_terrain_skips.fetch_add(1, std::memory_order_relaxed);
    if (need_lights) host->jni_light_bytes.fetch_add(l_bytes, std::memory_order_relaxed);
    else host->jni_light_skips.fetch_add(1, std::memory_order_relaxed);
    host->jni_bg_quad_bytes.fetch_add(bg_bytes, std::memory_order_relaxed);
    host->jni_fg_quad_bytes.fetch_add(fg_bytes, std::memory_order_relaxed);

    if (fg_ip) env->ReleaseIntArrayElements(fg_flags, fg_ip, JNI_ABORT);
    if (fg_fp) env->ReleaseFloatArrayElements(fg_floats, fg_fp, JNI_ABORT);
    if (bg_ip) env->ReleaseIntArrayElements(bg_flags, bg_ip, JNI_ABORT);
    if (bg_fp) env->ReleaseFloatArrayElements(bg_floats, bg_fp, JNI_ABORT);
    if (light_ptr) env->ReleaseByteArrayElements(light_levels, light_ptr, JNI_ABORT);
    if (id_ptr) env->ReleaseShortArrayElements(terrain_ids, id_ptr, JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeSyncWorld(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle,
    jlong seed,
    jlong player_x,
    jlong player_y,
    jlong hp,
    jlong inv_count) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return;
    eidolith_runtime_sync_world_v2(
        host->runtime,
        static_cast<uint64_t>(seed),
        static_cast<int64_t>(player_x),
        static_cast<int64_t>(player_y),
        static_cast<uint64_t>(hp < 0 ? 0 : hp),
        static_cast<uint64_t>(inv_count < 0 ? 0 : inv_count));
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeApplyTileEdit(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle,
    jlong tile_x,
    jlong tile_y,
    jint new_material,
    jfloat player_x,
    jfloat player_y) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return -1;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    const uint64_t event_id = ++host->edit_event_seq;
    const int64_t rev = eidolith_runtime_apply_tile_edit_event_v2(
        host->runtime,
        event_id,
        static_cast<int64_t>(tile_x),
        static_cast<int64_t>(tile_y),
        static_cast<uint16_t>(new_material < 0 ? 0 : new_material),
        player_x,
        player_y);
    if (rev >= 1) ++host->tile_edits;
    return static_cast<jlong>(rev);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeBeginWorldSession(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle,
    jlong seed) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return 0;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    host->edit_event_seq = 0;
    return static_cast<jlong>(eidolith_runtime_begin_world_session_v2(host->runtime, static_cast<uint64_t>(seed)));
}

extern "C" JNIEXPORT void JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeSetQaRejectEdits(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle,
    jboolean reject) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    eidolith_runtime_set_qa_reject_edits_v2(host->runtime, reject ? 1 : 0);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeAuthorizeTileEdit(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle,
    jlong session_id,
    jlong event_id,
    jlong tile_x,
    jlong tile_y,
    jint new_material,
    jfloat player_x,
    jfloat player_y) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return -1;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    const int64_t rev = eidolith_runtime_authorize_tile_edit_v2(
        host->runtime,
        static_cast<uint64_t>(session_id < 0 ? 0 : session_id),
        static_cast<uint64_t>(event_id < 0 ? 0 : event_id),
        static_cast<int64_t>(tile_x),
        static_cast<int64_t>(tile_y),
        static_cast<uint16_t>(new_material < 0 ? 0 : new_material),
        player_x,
        player_y);
    if (rev >= 1) ++host->tile_edits;
    return static_cast<jlong>(rev);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeStepAuthoritativeBody(
    JNIEnv* env,
    jclass /*clazz*/,
    jlong handle,
    jdouble x,
    jdouble y,
    jdouble vy,
    jboolean jump_held,
    jdouble move_axis,
    jboolean jump_pressed,
    jint solid_mask_5x5,
    jdoubleArray out_state) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime || !out_state || env->GetArrayLength(out_state) < 3) return -1;
    double buf[3]{x, y, vy};
    int32_t flags = -1;
    {
        std::lock_guard<std::mutex> lock(host->runtime_mu);
        flags = eidolith_runtime_step_authoritative_body_v2(
            host->runtime, x, y, vy, jump_held ? 1 : 0, move_axis, jump_pressed ? 1 : 0,
            static_cast<uint32_t>(solid_mask_5x5), buf);
    }
    if (flags >= 0) {
        env->SetDoubleArrayRegion(out_state, 0, 3, buf);
    }
    return static_cast<jint>(flags);
}

extern "C" JNIEXPORT void JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativePlaySound(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle,
    jint sound_id,
    jint priority,
    jfloat gain,
    jfloat dx,
    jfloat dy) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    if (eidolith_runtime_play_sound_v2(
            host->runtime,
            static_cast<uint32_t>(sound_id < 0 ? 0 : sound_id),
            static_cast<uint8_t>(priority < 0 ? 0 : (priority > 255 ? 255 : priority)),
            gain, dx, dy) == 0) {
        ++host->sound_events;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeSetAudioVolumes(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle,
    jint master,
    jint music,
    jint ambience,
    jint sfx,
    jint creatures,
    jboolean muted) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    eidolith_runtime_set_audio_mix_v2(
        host->runtime,
        static_cast<uint8_t>(master < 0 ? 0 : (master > 100 ? 100 : master)),
        static_cast<uint8_t>(music < 0 ? 0 : (music > 100 ? 100 : music)),
        static_cast<uint8_t>(ambience < 0 ? 0 : (ambience > 100 ? 100 : ambience)),
        static_cast<uint8_t>(sfx < 0 ? 0 : (sfx > 100 ? 100 : sfx)),
        static_cast<uint8_t>(creatures < 0 ? 0 : (creatures > 100 ? 100 : creatures)),
        muted ? 1 : 0);
}

extern "C" JNIEXPORT void JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeSetMusicState(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle,
    jint track_id,
    jint target_gain_pct) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    eidolith_runtime_set_music_state_v2(
        host->runtime,
        static_cast<uint8_t>(track_id < 0 ? 0 : (track_id > 4 ? 4 : track_id)),
        static_cast<uint8_t>(target_gain_pct < 0 ? 0 : (target_gain_pct > 100 ? 100 : target_gain_pct)));
}

extern "C" JNIEXPORT void JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeSetAmbienceState(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle,
    jint biome_id,
    jint rain_pct,
    jboolean underground,
    jint target_gain_pct) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    eidolith_runtime_set_ambience_state_v2(
        host->runtime,
        static_cast<uint8_t>(biome_id < 0 ? 0 : (biome_id > 3 ? 3 : biome_id)),
        static_cast<uint8_t>(rain_pct < 0 ? 0 : (rain_pct > 100 ? 100 : rain_pct)),
        underground ? 1 : 0,
        static_cast<uint8_t>(target_gain_pct < 0 ? 0 : (target_gain_pct > 100 ? 100 : target_gain_pct)));
}

extern "C" JNIEXPORT void JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeVulkanProofSnapshot(
    JNIEnv* env,
    jclass /*clazz*/,
    jlong handle,
    jlongArray out4) {
    const jsize length = out4 ? env->GetArrayLength(out4) : 0;
    if (length < 4) return;
    const bool detailed = length == 12;
    jlong buf[12] = {0, 0, 0, 0, -1};
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (host) {
        uint64_t snap[4]{};
        int64_t costs[8]{};
        host->vulkan.proofSnapshot(snap, detailed ? costs : nullptr);
        for (int i = 0; i < 4; ++i) buf[i] = static_cast<jlong>(snap[i]);
        if (detailed) for (int i = 0; i < 8; ++i) buf[4+i] = static_cast<jlong>(costs[i]);
    }
    env->SetLongArrayRegion(out4, 0, detailed ? 12 : 4, buf);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldBegin(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle, jlong seed) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return 0;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    return static_cast<jlong>(eidolith_world_begin_v2(host->runtime, static_cast<int64_t>(seed)));
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeCreateContinentalSave(
    JNIEnv* env, jclass, jlong seed, jlong high, jlong low, jint size, jint difficulty) {
    if (size < 0 || difficulty < 0 || difficulty > 2) return nullptr;
    std::vector<uint8_t> bytes(8192);
    const int32_t len = eidolith_world_create_continental_save_v2(seed, static_cast<uint64_t>(high),
        static_cast<uint64_t>(low), static_cast<uint32_t>(size), static_cast<uint32_t>(difficulty), bytes.data(), bytes.size());
    if (len <= 0 || static_cast<size_t>(len) > bytes.size()) return nullptr;
    jbyteArray result = env->NewByteArray(len);
    if (result) env->SetByteArrayRegion(result, 0, len, reinterpret_cast<const jbyte*>(bytes.data()));
    return result;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeCreateWatershed(
    JNIEnv* env, jclass, jlong seed, jlong high, jlong low, jint size, jint difficulty, jboolean sworn, jlong heroHigh, jlong heroLow, jboolean overdrive, jboolean unified) {
    if (size < 0 || difficulty < 0 || difficulty > 2) return nullptr;
    std::vector<uint8_t> bytes(8192);
    const auto create = unified ? eidolith_world_create_unified_v1
        : overdrive ? eidolith_world_create_overdrive_v1 : eidolith_world_create_watershed_v1;
    const int32_t len = create(seed, static_cast<uint64_t>(high),
        static_cast<uint64_t>(low), static_cast<uint32_t>(size), static_cast<uint32_t>(difficulty),
        sworn ? 1u : 0u, static_cast<uint64_t>(heroHigh), static_cast<uint64_t>(heroLow), bytes.data(), bytes.size());
    if (len <= 0 || static_cast<size_t>(len) > bytes.size()) return nullptr;
    jbyteArray result = env->NewByteArray(len);
    if (result) env->SetByteArrayRegion(result, 0, len, reinterpret_cast<const jbyte*>(bytes.data()));
    return result;
}

// Detached work. Never pin a managed array during a generator pass.
extern "C" JNIEXPORT jintArray JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeForgePreview(
    JNIEnv* env, jclass, jlong seed, jint size, jintArray config) {
    if (!config || env->GetArrayLength(config) != 24 || size < 0 || size > 6) return nullptr;
    jint values[24], words[1284];
    env->GetIntArrayRegion(config, 0, 24, values);
    if (env->ExceptionCheck() || eidolith_forge_preview_v1(seed, size, values, 24, words, 1284) != 1284)
        return nullptr;
    jintArray result = env->NewIntArray(1284);
    if (result) env->SetIntArrayRegion(result, 0, 1284, words);
    return result;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeForgeAffliction(
    JNIEnv*, jclass, jlong seed, jint choice) {
    return eidolith_forge_affliction_v1(seed, static_cast<uint32_t>(choice));
}

static jbyteArray createForgeSave(
    JNIEnv* env, jlong seed, jlong high, jlong low, jint size, jint difficulty,
    jboolean sworn, jlong heroHigh, jlong heroLow, jintArray config, jint choice) {
    if (!config || env->GetArrayLength(config) != 24 || size < 0 || size > 6 ||
        difficulty < 0 || difficulty > 2) return nullptr;
    jint values[24];
    env->GetIntArrayRegion(config, 0, 24, values);
    if (env->ExceptionCheck()) return nullptr;
    std::vector<uint8_t> bytes(8192);
    const int32_t len = choice >= 0
        ? eidolith_forge_create_v2(seed, high, low, size, difficulty, sworn ? 1u : 0u,
            heroHigh, heroLow, static_cast<uint32_t>(choice), values, 24, bytes.data(), bytes.size())
        : eidolith_forge_create_v1(seed, high, low, size, difficulty, sworn ? 1u : 0u,
        heroHigh, heroLow, values, 24, bytes.data(), bytes.size());
    if (len <= 0 || static_cast<size_t>(len) > bytes.size()) return nullptr;
    jbyteArray result = env->NewByteArray(len);
    if (result) env->SetByteArrayRegion(result, 0, len, reinterpret_cast<const jbyte*>(bytes.data()));
    return result;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeForgeCreate(
    JNIEnv* env, jclass, jlong seed, jlong high, jlong low, jint size, jint difficulty,
    jboolean sworn, jlong heroHigh, jlong heroLow, jintArray config) {
    return createForgeSave(env, seed, high, low, size, difficulty, sworn, heroHigh, heroLow, config, -1);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeForgeCreateV2(
    JNIEnv* env, jclass, jlong seed, jlong high, jlong low, jint size, jint difficulty,
    jboolean sworn, jlong heroHigh, jlong heroLow, jintArray config, jint choice) {
    if (choice < 0 || choice > 3) return nullptr;
    return createForgeSave(env, seed, high, low, size, difficulty, sworn, heroHigh, heroLow, config, choice);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeCreateOathSave(
    JNIEnv* env, jclass, jlong seed, jlong high, jlong low, jint size, jint difficulty, jlong heroHigh, jlong heroLow) {
    if (size < 0 || difficulty < 0 || difficulty > 2) return nullptr;
    std::vector<uint8_t> bytes(8192);
    const int32_t len = eidolith_world_create_oath_v1(seed, static_cast<uint64_t>(high),
        static_cast<uint64_t>(low), static_cast<uint32_t>(size), static_cast<uint32_t>(difficulty),
        static_cast<uint64_t>(heroHigh), static_cast<uint64_t>(heroLow), bytes.data(), bytes.size());
    if (len <= 0 || static_cast<size_t>(len) > bytes.size()) return nullptr;
    jbyteArray result = env->NewByteArray(len);
    if (result) env->SetByteArrayRegion(result, 0, len, reinterpret_cast<const jbyte*>(bytes.data()));
    return result;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldIsContinental(
    JNIEnv*, jclass, jlong handle) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    return eidolith_world_profile_v1(host->runtime) == 2 ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldTerrainQuery(
    JNIEnv*, jclass, jlong handle, jint x, jint y, jboolean elevation) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return INT32_MIN;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    return eidolith_world_terrain_query_v1(host->runtime, x, y, elevation);
}

// VSPR + VPC1 + WLD1 + RRT1 directory, bounded pages and LET1.
// Mirror ContinentalSlotSave.MAX_BYTES and Rust MAX_NATIVE_SAVE_LENGTH.
static constexpr jsize kMaxNativeSlot = 104 + 9 * 8192 + 38 + 4 + 50 + 40 + 262144 + 512 + 628 + 8 + 28;
extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeArchiveAllowed(
    JNIEnv* env, jclass, jbyteArray bytes, jlong high, jlong low) {
    if (!bytes) return JNI_FALSE;
    const jsize len = env->GetArrayLength(bytes);
    if (len <= 0 || len > kMaxNativeSlot) return JNI_FALSE;
    std::vector<uint8_t> buf(static_cast<size_t>(len));
    env->GetByteArrayRegion(bytes, 0, len, reinterpret_cast<jbyte*>(buf.data()));
    if (env->ExceptionCheck()) return JNI_FALSE;
    return vesperwake_archive_allowed_v1(buf.data(), buf.size(), static_cast<uint64_t>(high),
        static_cast<uint64_t>(low)) == 1 ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldDecode(
    JNIEnv* env, jclass /*clazz*/, jlong handle, jbyteArray bytes) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime || !bytes) return 0;
    const jsize len = env->GetArrayLength(bytes);
    if (len <= 0 || len > kMaxNativeSlot) return 0;
    std::vector<uint8_t> buf(static_cast<size_t>(len));
    env->GetByteArrayRegion(bytes, 0, len, reinterpret_cast<jbyte*>(buf.data()));
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    return static_cast<jlong>(eidolith_world_decode_v2(host->runtime, buf.data(), buf.size()));
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldEncode(
    JNIEnv* env, jclass /*clazz*/, jlong handle) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return nullptr;
    std::vector<uint8_t> buf(kMaxNativeSlot);
    int32_t n = 0;
    {
        std::lock_guard<std::mutex> lock(host->runtime_mu);
        n = eidolith_world_encode_v2(host->runtime, buf.data(), buf.size());
    }
    if (n <= 0 || static_cast<size_t>(n) > buf.size()) return nullptr;
    jbyteArray out = env->NewByteArray(n);
    if (!out) return nullptr;
    env->SetByteArrayRegion(out, 0, n, reinterpret_cast<const jbyte*>(buf.data()));
    return out;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldStepTick(
    JNIEnv* env, jclass /*clazz*/, jlong handle, jdouble moveAxis, jboolean jumpPressed,
    jdoubleArray outPose3, jlongArray outMeta3) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime || !outPose3 || !outMeta3) return -1;
    if (env->GetArrayLength(outPose3) < 3 || env->GetArrayLength(outMeta3) < 3) return -1;
    double pose[3] = {0.0, 0.0, 0.0};
    int64_t meta[3] = {0, 0, 0};
    int32_t flags = -1;
    {
        std::lock_guard<std::mutex> lock(host->runtime_mu);
        flags = eidolith_world_step_tick_v2(
            host->runtime, static_cast<double>(moveAxis), jumpPressed ? 1 : 0, pose, meta);
    }
    env->SetDoubleArrayRegion(outPose3, 0, 3, pose);
    jlong jmeta[3] = {static_cast<jlong>(meta[0]), static_cast<jlong>(meta[1]), static_cast<jlong>(meta[2])};
    env->SetLongArrayRegion(outMeta3, 0, 3, jmeta);
    return flags;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldWorkMine(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle, jlong sessionId, jlong eventId, jint tx, jint ty) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return -1;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    const int32_t r = eidolith_world_work_mine_v2(
        host->runtime, static_cast<uint64_t>(sessionId), static_cast<uint64_t>(eventId), tx, ty);
    if (r == 3) { host->tile_edits++; host->sound_events++; }
    return r;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldPlace(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle, jlong sessionId, jlong eventId, jint tx, jint ty, jint tile) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return -1;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    const int32_t r = eidolith_world_place_v2(
        host->runtime, static_cast<uint64_t>(sessionId), static_cast<uint64_t>(eventId), tx, ty, static_cast<uint8_t>(tile));
    if (r == 0) { host->tile_edits++; host->sound_events++; }
    return r;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWaterRoad(
    JNIEnv* env, jclass, jlong handle, jlong session, jint revision, jint verb, jint rune, jintArray out) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    constexpr jsize words = 28;
    if (!host || !host->runtime || !out || env->GetArrayLength(out) != words) return -1;
    jint frame[words]{};
    int32_t result;
    {
        std::lock_guard<std::mutex> lock(host->runtime_mu);
        result = eidolith_water_road_v1(host->runtime, session, revision, verb, rune, frame, words);
    }
    if (result >= 0) env->SetIntArrayRegion(out, 0, words, frame);
    return result;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldCraft(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle, jint recipeId, jint amount) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    const bool ok = eidolith_world_craft_v2(host->runtime, static_cast<uint32_t>(recipeId), amount) == 1;
    if (ok) host->sound_events++;
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldMineralState(
    JNIEnv* env, jclass /*clazz*/, jlong handle, jintArray outState4) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime || !outState4 || env->GetArrayLength(outState4) < 4) return JNI_FALSE;
    jint st[4]{};
    int32_t rc;
    {
        std::lock_guard<std::mutex> lock(host->runtime_mu);
        rc = eidolith_world_mineral_state_v1(host->runtime, st);
    }
    if (rc != 0) return JNI_FALSE;
    env->SetIntArrayRegion(outState4, 0, 4, st);
    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldCraftPick(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    const bool ok = eidolith_world_craft_pick_v2(host->runtime) == 1;
    if (ok) host->sound_events++;
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldBuildCamp(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle, jint x0, jint y0) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    const bool ok = eidolith_world_build_camp_v2(host->runtime, x0, y0) == 1;
    if (ok) { host->tile_edits += 2; host->sound_events++; }
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldBuildSwitchback(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle, jint x0, jint y0, jint dir) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    const bool ok = eidolith_world_build_switchback_v2(host->runtime, x0, y0, dir) == 1;
    if (ok) { host->tile_edits += 3; host->sound_events++; }
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldPilotCut(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle, jint tx, jint ty, jint dir) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    const bool ok = eidolith_world_pilot_cut_v2(host->runtime, tx, ty, dir) == 1;
    if (ok) { host->tile_edits += 2; host->sound_events++; }
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldSpendLumen(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    return eidolith_world_spend_lumen_v2(host->runtime) == 1 ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldReadSnapshot(
    JNIEnv* env, jclass /*clazz*/, jlong handle,
    jdoubleArray outPose3, jintArray outInv6, jlongArray outMeta4) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime || !outPose3 || !outInv6 || !outMeta4) return -1;
    if (env->GetArrayLength(outPose3) < 3 || env->GetArrayLength(outInv6) < 6 || env->GetArrayLength(outMeta4) < 4) return -1;
    double pose[3] = {0.0, 0.0, 0.0};
    int32_t inv[6] = {0, 0, 0, 0, 0, 0};
    int64_t meta[4] = {0, 0, 0, 0};
    int32_t rc = -1;
    {
        std::lock_guard<std::mutex> lock(host->runtime_mu);
        rc = eidolith_world_read_snapshot_v2(host->runtime, pose, inv, meta);
#ifdef VESPER_NIGHTFALL
        // The report's explicit 16-word read appends counters from the same owner
        // lock. The normal four-word call does no extra work or telemetry IO.
        if (rc == 0 && env->GetArrayLength(outMeta4) == 16) {
            uint64_t stats[12]{};
            const int view = eidolith_river_view_stats_v1(host->runtime, stats, 8);
            const int lighting = eidolith_world_glow_counts_v1(host->runtime, stats + 8, 4);
            if (view < 0 || lighting != 4) return -2;
            jlong words[12];
            for (int i = 0; i < 12; ++i)
                words[i] = i < 8 && view != 8 ? -1 : static_cast<jlong>(stats[i]);
            env->SetLongArrayRegion(outMeta4, 4, 12, words);
        }
#endif
    }
    env->SetDoubleArrayRegion(outPose3, 0, 3, pose);
    jint jinv[6] = {inv[0], inv[1], inv[2], inv[3], inv[4], inv[5]};
    env->SetIntArrayRegion(outInv6, 0, 6, jinv);
    jlong jmeta[4] = {static_cast<jlong>(meta[0]), static_cast<jlong>(meta[1]), static_cast<jlong>(meta[2]), static_cast<jlong>(meta[3])};
    env->SetLongArrayRegion(outMeta4, 0, 4, jmeta);
    return rc;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldSampleViewport(
    JNIEnv* env, jclass /*clazz*/, jlong handle, jint left, jint top, jint cols, jint rows, jbyteArray outCells, jboolean geological) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime || !outCells || cols <= 0 || rows <= 0) return -1;
    const int64_t total64 = static_cast<int64_t>(cols) * static_cast<int64_t>(rows);
    if (total64 <= 0 || total64 > 16384 || env->GetArrayLength(outCells) < total64 * (geological ? 2 : 1)) return -2;
    auto* buf = host->river_window;
    int32_t n = -1;
    {
        std::lock_guard<std::mutex> lock(host->runtime_mu);
        const auto read = geological ? eidolith_world_sample_lit_v2 : eidolith_world_sample_viewport_v2;
        n = read(
            host->runtime, left, top, static_cast<size_t>(cols), static_cast<size_t>(rows), buf);
        if (n > total64) return -2;
        if (n > 0) env->SetByteArrayRegion(outCells, 0, geological ? 2*n : n, reinterpret_cast<const jbyte*>(buf));
#ifdef VESPER_RIVER_OWNERS
        uint64_t evidence[8]{};
        if (n > 0 && eidolith_river_view_stats_v1(host->runtime,evidence,8)==8 &&
            (evidence[0] <= 3 || evidence[0]%120 == 0 || (geological && evidence[7] && evidence[0]<=64))) {
            using Value = unsigned long long;
            uint64_t glow[4]{};
            eidolith_world_glow_counts_v1(host->runtime,glow,4);
            int mapped = 0, extended = 0, colored = 0;
            for (int i = 0; i < n; ++i) {
                mapped += (buf[i] >> 3) > 0;
                extended += (buf[i] >> 3) > 10;
                colored += geological && (buf[i+n] & 7u) != 0;
            }
            __android_log_print(ANDROID_LOG_INFO, "RiverStrip",
              "v7 requests=%llu full=%llu sampled=%llu reused=%llu pans=%llu invalid=%llu idle=%llu edits=%llu classified=%d extended=%d light=%d windows=%llu hits=%llu patches=%llu nodes=%llu",
              Value(evidence[0]),Value(evidence[1]),Value(evidence[2]),Value(evidence[3]),
              Value(evidence[4]),Value(evidence[5]),Value(evidence[6]),Value(evidence[7]),mapped,extended,
              colored,Value(glow[0]),Value(glow[1]),Value(glow[2]),Value(glow[3]));
        }
#endif
#ifdef VESPER_HORIZON_COMPARISON
        uint64_t s[6]{};
        if (n > 0 && eidolith_horizon_view_stats_v1(host->runtime, s, 6) == 6 &&
            (s[0] <= 3 || s[0] % 120 == 0)) {
            using Count = unsigned long long;
            __android_log_print(ANDROID_LOG_INFO, "HorizonView",
                "v1 frame=%llu pages=%llu generated=%llu reused=%llu evicted=%llu invalidated=%llu",
                Count(s[0]), Count(s[1]), Count(s[2]), Count(s[3]), Count(s[4]), Count(s[5]));
        }
#endif
    }
    return n;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldBellBegin(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle, jint x, jint y, jint lampX, jint warningWindow) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    const bool ok = eidolith_world_bell_begin_v2(host->runtime, x, y, lampX, warningWindow) == 1;
    if (ok) host->sound_events++;
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldBellTick(
    JNIEnv* env, jclass /*clazz*/, jlong handle, jboolean guardPressed, jlongArray outView6) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime || !outView6 || env->GetArrayLength(outView6) < 6) return 0;
    int64_t view[6] = {0, 3, 3, 0, 0, 0};
    int32_t st = 0;
    {
        std::lock_guard<std::mutex> lock(host->runtime_mu);
        st = eidolith_world_bell_tick_v2(host->runtime, guardPressed ? 1 : 0, view);
    }
    jlong jv[6] = {view[0], view[1], view[2], view[3], view[4], view[5]};
    env->SetLongArrayRegion(outView6, 0, 6, jv);
    return st;
}

extern "C" JNIEXPORT void JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeWorldBellCancel(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return;
    std::lock_guard<std::mutex> lock(host->runtime_mu);
    eidolith_world_bell_cancel_v2(host->runtime);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeReadLeviathanFrame(
    JNIEnv* env, jclass /*clazz*/, jlong handle, jintArray outInts) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime || !outInts) return -1;
    const jsize len = env->GetArrayLength(outInts);
    if (len < 8) return -1;
    jint stackBuf[640];
    const jsize cap = len < 640 ? len : 640;
    int32_t written = 0;
    {
        std::lock_guard<std::mutex> lock(host->runtime_mu);
        written = eidolith_world_read_leviathan_frame_v2(
            host->runtime, reinterpret_cast<int32_t*>(stackBuf), static_cast<size_t>(cap));
    }
    if (written > cap) return -1;
    if (written > 0) {
        env->SetIntArrayRegion(outInts, 0, written, stackBuf);
    }
    return written;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeGetBackendInfoJson(
    JNIEnv* env,
    jclass /*clazz*/,
    jlong handle) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host) return env->NewStringUTF("{\"active_backend\":\"UNINITIALIZED\"}");
    const std::string vk = host->vulkan.backendInfoJson();
    const int32_t xruns = host->aaudio ? AAudioStream_getXRunCount(host->aaudio) : 0;
    const uint64_t cbs = host->audio_ctx.callbacks.load(std::memory_order_relaxed);
    const int64_t copy_us = host->last_jni_copy_us.load(std::memory_order_relaxed);
    const uint64_t copy_bytes = host->jni_bytes_copied.load(std::memory_order_relaxed);
    const uint64_t t_bytes = host->jni_terrain_bytes.load(std::memory_order_relaxed);
    const uint64_t l_bytes = host->jni_light_bytes.load(std::memory_order_relaxed);
    const uint64_t bg_bytes = host->jni_bg_quad_bytes.load(std::memory_order_relaxed);
    const uint64_t fg_bytes = host->jni_fg_quad_bytes.load(std::memory_order_relaxed);
    const uint64_t t_skips = host->jni_terrain_skips.load(std::memory_order_relaxed);
    const uint64_t l_skips = host->jni_light_skips.load(std::memory_order_relaxed);
    char tail[896];
    std::snprintf(
        tail, sizeof(tail),
        ",\"aaudio_active\":%s,\"aaudio_callbacks\":%llu,\"aaudio_xruns\":%d,"
        "\"native_tile_edits\":%llu,\"native_sound_events\":%llu,"
        "\"last_jni_copy_us\":%lld,\"jni_bytes_copied\":%llu,"
        "\"jni_terrain_bytes\":%llu,\"jni_light_bytes\":%llu,"
        "\"jni_bg_quad_bytes\":%llu,\"jni_fg_quad_bytes\":%llu,"
        "\"jni_terrain_skips\":%llu,\"jni_light_skips\":%llu,\"display_deferrals\":%llu}",
        host->audio_active ? "true" : "false",
        static_cast<unsigned long long>(cbs),
        xruns,
        static_cast<unsigned long long>(host->tile_edits),
        static_cast<unsigned long long>(host->sound_events),
        static_cast<long long>(copy_us),
        static_cast<unsigned long long>(copy_bytes),
        static_cast<unsigned long long>(t_bytes),
        static_cast<unsigned long long>(l_bytes),
        static_cast<unsigned long long>(bg_bytes),
        static_cast<unsigned long long>(fg_bytes),
        static_cast<unsigned long long>(t_skips),
        static_cast<unsigned long long>(l_skips),
        static_cast<unsigned long long>(host->display_deferrals.load(std::memory_order_relaxed)));
    std::string out;
    out.reserve(vk.size() + sizeof(tail));
    out.append("{\"lumen\":");
    out.append(vk);
    out.append(tail);
    return env->NewStringUTF(out.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeExportSentinelJson(
    JNIEnv* env,
    jclass /*clazz*/,
    jlong handle) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !host->runtime) return env->NewStringUTF("{}");
    uint8_t buf[4096];
    int32_t written;
    {
        // Export borrows the mutable simulation owner. AAudio owns a separate stream.
        std::lock_guard<std::mutex> lock(host->runtime_mu);
        written = eidolith_runtime_export_sentinel_json_v2(host->runtime, buf, sizeof(buf) - 1);
    }
    if (written <= 0) return env->NewStringUTF("{}");
    buf[written] = '\0';
    return env->NewStringUTF(reinterpret_cast<const char*>(buf));
}

extern "C" JNIEXPORT void JNICALL
Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_nativeDestroy(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host) return;
    RIVER_HOST("closing");
    closeAudioOutput(host);
    host->vulkan.detachSurface();
    if (host->runtime) {
        eidolith_runtime_destroy_v2(host->runtime);
        host->runtime = nullptr;
    }
    if (host->audio_ctx.audio_stream) {
        eidolith_audio_stream_destroy_v2(host->audio_ctx.audio_stream);
        host->audio_ctx.audio_stream = nullptr;
    }
    RIVER_HOST("runtime-closed");
    delete host;
}
