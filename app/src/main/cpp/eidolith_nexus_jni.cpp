// SPDX-License-Identifier: Apache-2.0
// NEXUS Android JNI + AAudio low-latency host bridge for the unified EIDOLITH runtime.
//
// Ownership contract:
//  - EidolithRuntime* is owned exclusively by the Java/UI/simulation thread.
//  - EidolithAudioStream* is extracted ONCE via eidolith_runtime_take_audio_stream_v2
//    and owned exclusively by the real-time AAudio data callback thread.
//  - nativeDestroy stops and closes the AAudioStream BEFORE destroying EidolithAudioStream
//    and EidolithRuntime so no concurrent callback can touch freed memory.

#include <aaudio/AAudio.h>
#include <android/log.h>
#include <jni.h>

#include <cstdint>
#include <cstring>
#include <memory>
#include <string>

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

} // extern "C"

namespace {

constexpr uint32_t kAbiVersionV2 = 2;

struct NexusHost {
    EidolithRuntime* runtime{nullptr};
    EidolithAudioStream* audio_stream{nullptr};
    AAudioStream* aaudio{nullptr};
    bool audio_active{false};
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
    auto* stream = static_cast<EidolithAudioStream*>(user_data);
    eidolith_audio_stream_render_v2(
        stream,
        static_cast<float*>(audio_data),
        static_cast<size_t>(num_frames));
    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}

void openAudioOutput(NexusHost* host, int32_t requested_rate_hz) {
    if (!host->audio_stream) return;
    AAudioStreamBuilder* builder = nullptr;
    if (AAudio_createStreamBuilder(&builder) != AAUDIO_OK || !builder) return;

    AAudioStreamBuilder_setDirection(builder, AAUDIO_DIRECTION_OUTPUT);
    AAudioStreamBuilder_setPerformanceMode(builder, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
    AAudioStreamBuilder_setSharingMode(builder, AAUDIO_SHARING_MODE_SHARED);
    AAudioStreamBuilder_setFormat(builder, AAUDIO_FORMAT_PCM_FLOAT);
    AAudioStreamBuilder_setChannelCount(builder, 2);
    AAudioStreamBuilder_setSampleRate(builder, requested_rate_hz > 0 ? requested_rate_hz : 48000);
    AAudioStreamBuilder_setDataCallback(builder, onAudioData, host->audio_stream);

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
    if (!host->runtime) {
        return 0;
    }
    host->audio_stream = eidolith_runtime_take_audio_stream_v2(host->runtime);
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
    inp.move_x = move_x;
    inp.move_y = move_y;

    EidolithRuntimeStepOutputV2 out{};
    return eidolith_runtime_step_v2(host->runtime, &inp, &out) == 0 ? JNI_TRUE : JNI_FALSE;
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
    if (host->aaudio) {
        if (paused) {
            AAudioStream_requestPause(host->aaudio);
        } else {
            AAudioStream_requestStart(host->aaudio);
        }
    }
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
    // Stop and close AAudio callback FIRST so no thread can still touch audio_stream.
    closeAudioOutput(host);
    if (host->runtime) {
        eidolith_runtime_destroy_v2(host->runtime);
        host->runtime = nullptr;
    }
    if (host->audio_stream) {
        eidolith_audio_stream_destroy_v2(host->audio_stream);
        host->audio_stream = nullptr;
    }
    delete host;
}
