#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Host-only: consumes six reviewed disposable PRISMA capture members, not a player save.
set -euo pipefail
[[ $# == 1 ]] || { printf 'usage: %s DISPOSABLE_CAPTURE_DIRECTORY\n' "$0" >&2; exit 2; }
capture=$(realpath -- "$1")
[[ -d "$capture" ]]
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-$work/target}"
cargo run --offline --locked --quiet --manifest-path engine/eidolith/Cargo.toml \
  --example viewport_live_canvas_check -- "$capture"
cargo run --offline --locked --quiet --manifest-path engine/eidolith/Cargo.toml \
  --example viewport_live_gpu_replay -- "$capture" "$work"
glslangValidator -V --target-env vulkan1.0 shaders/eidolith_viewport_proof.comp -o "$work/viewport.spv"
spirv-val --target-env vulkan1.0 "$work/viewport.spv"
"${CXX:-c++}" -std=c++17 -Wall -Wextra -Werror -Wno-missing-field-initializers -pedantic -O2 \
  tests/eidolith_viewport_vulkan.cpp -lvulkan -o "$work/viewport-vk"
for phase in 0 1; do
  timeout 15s "$work/viewport-vk" "$work/viewport.spv" "$work/live-$phase.words" "$work/live-$phase.rgba"
done
# Swapping a proven oracle is guaranteed to differ at the visible mining witness.
if timeout 15s "$work/viewport-vk" "$work/viewport.spv" "$work/live-0.words" "$work/live-1.rgba" >"$work/negative.log" 2>&1; then
  echo 'Vulkan accepted the other phase as its oracle' >&2; exit 1
fi
grep -Fq 'Viewport differs at' "$work/negative.log"
echo 'EIDOLITH_LIVE_GPU_REPLAY_PASS: before/after host Vulkan match; swapped oracle rejected'
