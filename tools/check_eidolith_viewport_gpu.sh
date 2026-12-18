#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Host-only correctness proof. Requires Rust, C++17, Vulkan headers/loader, glslang, SPIRV-Tools and software Vulkan.
set -euo pipefail
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-"$work/target"}"
EIDOLITH_GPU_FIXTURE_DIR="$work" cargo test --offline --locked \
  --manifest-path engine/eidolith/Cargo.toml --test viewport_gpu_fixture
glslangValidator -V --target-env vulkan1.0 shaders/eidolith_viewport_proof.comp -o "$work/viewport.spv"
spirv-val --target-env vulkan1.0 "$work/viewport.spv"
"${CXX:-c++}" -std=c++17 -Wall -Wextra -Werror -Wno-missing-field-initializers -pedantic -O2 \
  tests/eidolith_viewport_vulkan.cpp -lvulkan -o "$work/viewport-vk"
for index in 0 1 2 3; do
  timeout 15s "$work/viewport-vk" "$work/viewport.spv" "$work/case-$index.words" "$work/case-$index.rgba"
done
# The actual shader still runs for this negative test; substitute a different known-good frame.
if timeout 15s "$work/viewport-vk" "$work/viewport.spv" "$work/case-0.words" "$work/case-1.rgba" >"$work/negative.log" 2>&1; then
  echo 'Invalid oracle accepted' >&2
  exit 1
fi
grep -Fq 'Viewport differs at' "$work/negative.log"
