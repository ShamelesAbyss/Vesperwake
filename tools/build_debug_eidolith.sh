#!/usr/bin/env bash
# Same Rust/NDK target as Ascension, in the disposable debug build jobs only.
set -euo pipefail
test "$(git rev-parse HEAD)" = "$GITHUB_SHA"
sdkmanager="$(command -v sdkmanager || printf '%s/cmdline-tools/latest/bin/sdkmanager' "$ANDROID_HOME")"
test -x "$sdkmanager"
# Hosted runners occasionally receive an incomplete NDK archive. Retry the
# same pinned packages through SDK Manager, retaining its integrity checks.
for attempt in 1 2 3; do
  if "$sdkmanager" "ndk;27.2.12479018" "cmake;3.22.1" </dev/null; then break; fi
  if (( attempt == 3 )); then exit 1; fi
  sleep "$((5 * attempt))"
done
export RUSTUP_TOOLCHAIN=1.100.1
rustup toolchain install "$RUSTUP_TOOLCHAIN" --profile minimal --target x86_64-linux-android
ndk="$ANDROID_HOME/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin"
export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="$ndk/x86_64-linux-android26-clang"
export CARGO_TARGET_DIR="$GITHUB_WORKSPACE/engine/eidolith-ffi/target"
test -x "$CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER"
features=()
if [[ ${HORIZON_COMPARISON:-false} == true ]]; then
    export CARGO_TARGET_DIR="$CARGO_TARGET_DIR/horizon"
    features=(--features horizon-comparison)
fi
cargo build "${features[@]}" --manifest-path engine/eidolith-ffi/Cargo.toml --offline --locked --release --target x86_64-linux-android
archive="$CARGO_TARGET_DIR/x86_64-linux-android/release/libeidolith_ffi.a"
test -s "$archive"
"$ndk/llvm-nm" --defined-only "$archive" > "$RUNNER_TEMP/eidolith-debug-exports.txt"
grep -Eq '[[:space:]]eidolith_runtime_create_v2$' "$RUNNER_TEMP/eidolith-debug-exports.txt"
