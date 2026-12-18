#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Requires an existing core.jar, JDK, Kotlin compiler, Rust and C++17. No Android SDK or GPU.
set -euo pipefail
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
core="${EIDOLITH_CORE_JAR:-core/build/libs/core.jar}"
[[ -s "$core" ]] || { printf 'Build :core:jar offline or set EIDOLITH_CORE_JAR.\n' >&2; exit 2; }
route=app/src/eidolithStrataLabTest/java/com/shamelessabyss/vesperwake/eidolith/EidolithSeededCameraRoute.kt
"${KOTLINC:-kotlinc}" "$route" tests/EidolithSeededCameraRouteCheck.kt \
  -classpath "$core" -include-runtime -d "$work/route.jar"
java -cp "$work/route.jar:$core" com.shamelessabyss.vesperwake.eidolith.EidolithSeededCameraRouteCheckKt "$work"
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-$work/target}"
cargo build --offline --locked --release --manifest-path engine/eidolith-ffi/Cargo.toml
"${CXX:-c++}" -std=c++17 -Wall -Wextra -Werror -pedantic -O2 \
  -Iapp/src/main/cpp -Iengine/eidolith-ffi/include tests/eidolith_seeded_camera_route.cpp \
  "$CARGO_TARGET_DIR/release/libeidolith_ffi.a" -pthread -ldl -lm -o "$work/verify"
"$work/verify" "$work/route.edl1" "$work/route.txt"
