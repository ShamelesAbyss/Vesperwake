#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
export CARGO_TARGET_DIR="$work/target"
fixture="$root/engine/eidolith/fixtures/replay-lab-v1.txt"

cargo build --offline --locked --release --manifest-path "$root/engine/eidolith-ffi/Cargo.toml"
cargo run --offline --locked --release --manifest-path "$root/engine/eidolith/Cargo.toml" \
  --example replay_lab -- --fixture "$fixture" --output "$work/frames" "$@"

"${CXX:-c++}" -std=c++17 -O2 -Wall -Wextra -Werror -pedantic \
  -I"$root/app/src/main/cpp" -I"$root/engine/eidolith-ffi/include" \
  "$root/tests/eidolith_replay_lab.cpp" "$CARGO_TARGET_DIR/release/libeidolith_ffi.a" \
  -pthread -ldl -lm -o "$work/eidolith_replay_lab_cpp"
"$work/eidolith_replay_lab_cpp" "$work/frames"
