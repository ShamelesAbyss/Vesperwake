#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
fixture="${1:-"$root/../fixtures/viewport-v1.hex"}"
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
target="${CARGO_TARGET_DIR:-"$work/target"}"
export CARGO_TARGET_DIR="$target"
cargo build --offline --locked --release --manifest-path "$root/Cargo.toml"
printf '#include "eidolith_frame_v1.h"\n' |
  "${CC:-cc}" -I"$root/include" -x c -std=c11 -Werror -Wall -Wextra -fsyntax-only -
"${CXX:-c++}" -I"$root/include" -std=c++17 -Werror -Wall -Wextra -pedantic \
  "$root/tests/frame_v1.cpp" "$target/release/libeidolith_ffi.a" \
  -pthread -ldl -lm -o "$work/frame_v1"
"$work/frame_v1" "$fixture"
