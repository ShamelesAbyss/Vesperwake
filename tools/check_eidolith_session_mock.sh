#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
cd "$(dirname "$0")/.."
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT

# A Linux host deliberately supplies no real Android surface. Use the actual
# JDK JNI ABI and Vulkan headers, with only Android window declarations stubbed.
jdk=${JAVA_HOME:-}
if [[ -z "$jdk" ]]; then
  javac=$(command -v javac) || { echo "Set JAVA_HOME to a JDK or put javac on PATH." >&2; exit 2; }
  jdk=$(dirname "$(dirname "$(readlink -f "$javac")")")
fi
[[ -f "$jdk/include/jni.h" && -f "$jdk/include/linux/jni_md.h" ]] || {
  echo "Linux JDK JNI headers not found under JAVA_HOME: $jdk" >&2; exit 2;
}
mkdir "$scratch/android"
cat > "$scratch/android/native_window_jni.h" <<'HEADER'
#pragma once
#include <cstdint>
#include <jni.h>
extern "C" {
struct ANativeWindow;
ANativeWindow* ANativeWindow_fromSurface(JNIEnv*, jobject);
void ANativeWindow_release(ANativeWindow*);
std::int32_t ANativeWindow_getWidth(ANativeWindow*);
std::int32_t ANativeWindow_getHeight(ANativeWindow*);
}
HEADER

compile_mock() {
  "${CXX:-c++}" -std=c++17 -Wall -Wextra -Werror -Wno-missing-field-initializers \
    -I"$scratch" -I"$jdk/include" -I"$jdk/include/linux" \
    -Iapp/src/main/cpp -Iengine/eidolith-ffi/include "$@" \
    tests/eidolith_wsi_session_mock.cpp -pthread -lvulkan
}
symbol=Java_com_shamelessabyss_vesperwake_eidolith_EidolithStrataPresentation_nativeSessionIdentity
compile_mock -o "$scratch/session-mock"
nm -g --defined-only "$scratch/session-mock" > "$scratch/standalone.symbols"
if grep -Fq "$symbol" "$scratch/standalone.symbols"; then
  echo "Standalone WSI unexpectedly exposes Strata identity." >&2
  exit 1
fi
timeout 15s "$scratch/session-mock"
compile_mock -DVESPER_EIDOLITH_WSI_IDENTITY=1 -Iapp/src/eidolithStrataLab/cpp \
  -o "$scratch/session-identity-mock"
nm -g --defined-only "$scratch/session-identity-mock" > "$scratch/strata.symbols"
grep -Fq "$symbol" "$scratch/strata.symbols"
timeout 15s "$scratch/session-identity-mock"
