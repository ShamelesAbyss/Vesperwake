// SPDX-License-Identifier: Apache-2.0
#include <jni.h>

#include <cstddef>
#include <cstdint>

#include "eidolith_frame_v1.h"

namespace {
jmethodID is_read_only = nullptr;

bool window_fits(JNIEnv* env, jobject buffer, jint offset, jint length) {
    if (buffer == nullptr || offset < 0 || length < 0) return false;
    const jlong capacity = env->GetDirectBufferCapacity(buffer);
    if (capacity < 0 || offset > capacity) return false;
    return length <= capacity - offset;
}
}  // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    void* raw_env = nullptr;
    if (vm->GetEnv(&raw_env, JNI_VERSION_1_6) != JNI_OK || raw_env == nullptr) {
        return JNI_ERR;
    }
    auto* env = static_cast<JNIEnv*>(raw_env);
    const jclass byte_buffer = env->FindClass("java/nio/ByteBuffer");
    if (byte_buffer == nullptr) return JNI_ERR;
    is_read_only = env->GetMethodID(byte_buffer, "isReadOnly", "()Z");
    env->DeleteLocalRef(byte_buffer);
    return is_read_only != nullptr ? JNI_VERSION_1_6 : JNI_ERR;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithJniLab_nativeFrame(
    JNIEnv* env, jclass, jobject input, jint input_offset, jint input_bytes,
    jobject output, jint output_offset, jint output_bytes
) {
    if (is_read_only == nullptr ||
        !window_fits(env, input, input_offset, input_bytes) ||
        !window_fits(env, output, output_offset, output_bytes)) {
        return EIDOLITH_FRAME_V1_BAD_BUFFER;
    }
    // The JVM can expose both read-only and writable DirectByteBuffer addresses.
    // Check explicitly before forming an output window, even for reflective calls.
    const jboolean output_is_read_only = env->CallBooleanMethod(output, is_read_only);
    if (env->ExceptionCheck() || output_is_read_only != JNI_FALSE) {
        return EIDOLITH_FRAME_V1_BAD_BUFFER;
    }

    // JNI refs keep actual storage live for this synchronous call. The method
    // signature only accepts ByteBuffer, so capacity and offset are byte counts.
    const auto* src = static_cast<const std::uint8_t*>(env->GetDirectBufferAddress(input));
    auto* dst = static_cast<std::uint8_t*>(env->GetDirectBufferAddress(output));
    if (src == nullptr || dst == nullptr) return EIDOLITH_FRAME_V1_BAD_BUFFER;

    // No foreign pointer is cached. The Rust ABI rejects overlapping windows
    // before dereferencing either and commits only fully accepted output.
    return static_cast<jint>(eidolith_frame_v1(
        src + input_offset, static_cast<std::size_t>(input_bytes),
        dst + output_offset, static_cast<std::size_t>(output_bytes)
    ));
}
