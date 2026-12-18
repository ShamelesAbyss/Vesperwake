#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
[[ $# == 1 ]] || { printf 'usage: %s <new debug assets output directory>\n' "$0" >&2; exit 2; }
out=$(realpath -m -- "$1")
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-"$work/target"}"
EIDOLITH_GPU_FIXTURE_DIR="$work" cargo test --offline --locked \
  --manifest-path engine/eidolith/Cargo.toml --test viewport_gpu_fixture
capture=engine/eidolith/fixtures/disposable-canvas
(cd "$capture" && sha256sum --strict -c SHA256SUMS)
cargo run --offline --locked --quiet --manifest-path engine/eidolith/Cargo.toml \
  --example viewport_live_canvas_check -- "$capture"
cargo run --offline --locked --quiet --manifest-path engine/eidolith/Cargo.toml \
  --example viewport_live_gpu_replay -- "$capture" "$work"
glslangValidator -V --target-env vulkan1.0 shaders/eidolith_viewport_proof.comp -o "$work/viewport.spv"
spirv-val --target-env vulkan1.0 "$work/viewport.spv"
mkdir -p -- "$out"
for asset in viewport.spv case-0.words case-0.rgba case-1.words case-1.rgba live-0.words live-0.rgba live-1.words live-1.rgba; do
  cp -- "$work/$asset" "$out/$asset"
done
