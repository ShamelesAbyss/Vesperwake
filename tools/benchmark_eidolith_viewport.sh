#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
root="${EIDOLITH_BENCH_SOURCE:-$here}"
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
export CARGO_TARGET_DIR="$work/target"
ffi="$root/engine/eidolith-ffi"
cxx="${CXX:-c++}"
printf '# Commit: %s\n' "$(git -C "$root" rev-parse HEAD 2>/dev/null || printf unknown)"
if [[ -n "$(git -C "$root" status --porcelain -- engine 2>/dev/null || true)" ]]; then
  printf '# Engine working tree has local changes; commit alone does not identify inputs.\n'
fi
printf '# Host: %s\n' "$(uname -srm)"
command -v cargo >/dev/null || { printf "cargo is required.\n" >&2; exit 127; }
command -v rustc >/dev/null || { printf "rustc is required.\n" >&2; exit 127; }
printf '# Compiler: %s; %s\n' "$(rustc --version)" "$("$cxx" -dumpversion)"
cargo build --offline --locked --release --manifest-path "$ffi/Cargo.toml"
"$cxx" -O2 -std=c++17 -Wall -Wextra -Werror -pedantic -I"$ffi/include" \
  "$here/engine/eidolith-ffi/bench/viewport.cpp" "$CARGO_TARGET_DIR/release/libeidolith_ffi.a" \
  -pthread -ldl -lm -o "$work/viewport_bench"
"$work/viewport_bench" "$@"
