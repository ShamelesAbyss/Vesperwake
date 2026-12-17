#!/usr/bin/env bash
set -euo pipefail
test_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
lab_root="$(cd "$test_dir/../../.." && pwd)"
native_root="${EIDOLITH_NATIVE_SOURCE_ROOT:-"$lab_root"}"
jni_src="$lab_root/app/src/eidolithLab"
: "${JAVA_HOME:?Set JAVA_HOME to a JDK with JNI headers}"
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-"$work/target"}"
cargo build --offline --locked --release --manifest-path "$native_root/engine/eidolith-ffi/Cargo.toml"

"${CXX:-c++}" -std=c++17 -shared -fPIC -fvisibility=hidden -Wall -Wextra -Werror -pedantic \
  -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" -I"$native_root/engine/eidolith-ffi/include" \
  "$jni_src/cpp/eidolith_jni.cpp" "$CARGO_TARGET_DIR/release/libeidolith_ffi.a" \
  -Wl,--exclude-libs,ALL -Wl,--no-undefined -pthread -ldl -lm -o "$work/libvesper_eidolith_lab.so"

sources=("$jni_src/java/com/shamelessabyss/vesperwake/eidolith/EidolithJniLab.kt" "$test_dir/JniRoundTrip.kt")
if [[ -n "${KOTLIN_STDLIB:-}" ]]; then
  # A caller with a separately provisioned compiler/standard-library JAR
  # can supply a kotlinc-compatible shim and keep this fully offline.
  "${KOTLINC:-kotlinc}" -no-stdlib -no-reflect -classpath "$KOTLIN_STDLIB" "${sources[@]}" -d "$work/test.jar"
  classpath="$work/test.jar:$KOTLIN_STDLIB"
else
  "${KOTLINC:-kotlinc}" "${sources[@]}" -include-runtime -d "$work/test.jar"
  classpath="$work/test.jar"
fi
fixture="$native_root/engine/fixtures/viewport-v1.hex"
main=com.shamelessabyss.vesperwake.eidolith.JniRoundTripKt
"$JAVA_HOME/bin/java" -Xcheck:jni -Djava.library.path="$work" -cp "$classpath" "$main" "$fixture"
"$JAVA_HOME/bin/java" -Xcheck:jni -Djava.library.path="$work/unavailable" -cp "$classpath" "$main" "$fixture" --unavailable
