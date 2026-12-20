#!/usr/bin/env bash
# This archive is for disposable x86_64 Android verification only.
set -euo pipefail
cd "$(dirname "$0")/.."
export RUSTUP_TOOLCHAIN=1.100.1
target=x86_64-linux-android
rustup toolchain install "$RUSTUP_TOOLCHAIN" --profile minimal --target "$target"
ndk="$ANDROID_HOME/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin"
export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="$ndk/x86_64-linux-android26-clang"
export CARGO_TARGET_DIR="$PWD/engine/eidolith-ffi/target"
test -x "$CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER"
cargo build --manifest-path engine/eidolith-ffi/Cargo.toml --offline --locked --release --target "$target"
archive="$CARGO_TARGET_DIR/$target/release/libeidolith_ffi.a"
test -s "$archive"
exports=$(mktemp)
trap 'rm -f "$exports"' EXIT
"$ndk/llvm-nm" --defined-only "$archive" > "$exports"
grep -Eq '[[:space:]]eidolith_runtime_create_v2$' "$exports"
