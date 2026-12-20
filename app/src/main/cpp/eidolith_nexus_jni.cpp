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

#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <memory>
#include <string>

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
int32_t eidolith_runtime_play_sound_v2(
    EidolithRuntime* handle,
    uint32_t sound_id,
    uint8_t priority,
    float gain,
    float dx,
    float dy);
int32_t eidolith_runtime_set_gpu_duration_us_v2(
    EidolithRuntime* handle,
    uint8_t has_sample,
    uint64_t gpu_us);

} // extern "C"

namespace {

constexpr uint32_t kAbiVersionV2 = 2;

struct AudioCallbackCtx {
    EidolithAudioStream* audio_stream{nullptr};
    std::atomic<uint64_t> callbacks{0};
};

struct NexusHost {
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
    host->audio_ctx.audio_stream = eidolith_runtime_take_audio_stream_v2(host->runtime);
    openAudioOutput(host.get(), sample_rate_hz);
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
    jboolean fold_transition) {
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

    const int64_t gpu_us = host->vulkan.lastGpuPassUs();
    eidolith_runtime_set_gpu_duration_us_v2(
        host->runtime,
        gpu_us >= 0 ? 1 : 0,
        gpu_us >= 0 ? static_cast<uint64_t>(gpu_us) : 0ULL);

    EidolithRuntimeStepOutputV2 out{};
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
    eidolith_runtime_set_audio_paused_v2(host->runtime, paused ? 1 : 0);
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
    jint fg_count) {
    auto* host = reinterpret_cast<NexusHost*>(handle);
    if (!host || !terrain_ids || !light_levels) return JNI_FALSE;
    const jsize id_len = env->GetArrayLength(terrain_ids);
    const jsize light_len = env->GetArrayLength(light_levels);
    jshort* id_ptr = env->GetShortArrayElements(terrain_ids, nullptr);
    if (!id_ptr) return JNI_FALSE;
    jbyte* light_ptr = env->GetByteArrayElements(light_levels, nullptr);
    if (!light_ptr) {
        env->ReleaseShortArrayElements(terrain_ids, id_ptr, JNI_ABORT);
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
        reinterpret_cast<const float*>(fg_fp), reinterpret_cast<const int32_t*>(fg_ip), safe_fg);
    const int64_t copy_us = static_cast<int64_t>(
        std::chrono::duration_cast<std::chrono::microseconds>(
            std::chrono::steady_clock::now() - t0).count());
    host->last_jni_copy_us.store(copy_us, std::memory_order_relaxed);
    host->jni_bytes_copied.fetch_add(
        static_cast<uint64_t>(id_len) * sizeof(int16_t) +
        static_cast<uint64_t>(light_len) +
        static_cast<uint64_t>(safe_bg + safe_fg) * (16u * sizeof(float) + sizeof(int32_t)),
        std::memory_order_relaxed);

    if (fg_ip) env->ReleaseIntArrayElements(fg_flags, fg_ip, JNI_ABORT);
    if (fg_fp) env->ReleaseFloatArrayElements(fg_floats, fg_fp, JNI_ABORT);
    if (bg_ip) env->ReleaseIntArrayElements(bg_flags, bg_ip, JNI_ABORT);
    if (bg_fp) env->ReleaseFloatArrayElements(bg_floats, bg_fp, JNI_ABORT);
    env->ReleaseByteArrayElements(light_levels, light_ptr, JNI_ABORT);
    env->ReleaseShortArrayElements(terrain_ids, id_ptr, JNI_ABORT);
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
    if (eidolith_runtime_play_sound_v2(
            host->runtime,
            static_cast<uint32_t>(sound_id < 0 ? 0 : sound_id),
            static_cast<uint8_t>(priority < 0 ? 0 : (priority > 255 ? 255 : priority)),
            gain, dx, dy) == 0) {
        ++host->sound_events;
    }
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
    char tail[256];
    std::snprintf(
        tail, sizeof(tail),
        ",\"aaudio_active\":%s,\"aaudio_callbacks\":%llu,\"aaudio_xruns\":%d,"
        "\"native_tile_edits\":%llu,\"native_sound_events\":%llu,"
        "\"last_jni_copy_us\":%lld,\"jni_bytes_copied\":%llu}",
        host->audio_active ? "true" : "false",
        static_cast<unsigned long long>(cbs),
        xruns,
        static_cast<unsigned long long>(host->tile_edits),
        static_cast<unsigned long long>(host->sound_events),
        static_cast<long long>(copy_us),
        static_cast<unsigned long long>(copy_bytes));
    std::string out;
    out.reserve(vk.size() + 300);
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
    const int32_t written = eidolith_runtime_export_sentinel_json_v2(host->runtime, buf, sizeof(buf) - 1);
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
    delete host;
}
