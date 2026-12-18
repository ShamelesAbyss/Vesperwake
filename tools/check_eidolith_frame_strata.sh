#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
cd "$(dirname "$0")/.."
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-"$scratch/target"}"
cargo build --offline --locked --release --manifest-path engine/eidolith-ffi/Cargo.toml
cxx="${CXX:-c++}"
"$cxx" -std=c++17 -Wall -Wextra -Werror -pedantic -O2 \
  -Iapp/src/main/cpp -Iengine/eidolith-ffi/include tests/eidolith_frame_strata.cpp \
  "$CARGO_TARGET_DIR/release/libeidolith_ffi.a" -pthread -ldl -lm -o "$scratch/bridge"
"$scratch/bridge"
if [[ "${1:-}" == "--vulkan" ]]; then
  glslangValidator -V --target-env vulkan1.0 shaders/eidolith_strata.comp -o "$scratch/strata.spv"
  spirv-val --target-env vulkan1.0 "$scratch/strata.spv"
  "$cxx" -std=c++17 -Wall -Wextra -Werror -Wno-missing-field-initializers \
    tests/vulkan_readback.cpp -lvulkan -o "$scratch/readback"
  "$cxx" -std=c++17 -Wall -Wextra -Werror -O2 tests/eidolith_strata.cpp -o "$scratch/reference"
  # Produce the manifest first so a Rust/crop failure cannot be masked by
  # process substitution or a pipeline that yields no test cases.
  {
    "$scratch/bridge" --strata-grid
    "$scratch/bridge" --revealed-grid
    "$scratch/bridge" --boundary-grids
  } > "$scratch/grids.txt"
  mapfile -t grids < "$scratch/grids.txt"
  [[ "${#grids[@]}" -eq 8 ]]
  for grid in "${grids[@]}"; do
    [[ "$grid" =~ ^[0-5]{32}$ ]]
    "$scratch/reference" "$grid" > "$scratch/expected.rgba"
    timeout 20s "$scratch/readback" "$scratch/strata.spv" "$scratch/expected.rgba" "$grid"
  done
  echo 'EIDOLITH_FRAME_STRATA_VULKAN_PASS: concealed, revealed and six boundary Rust-frame projections'
elif [[ $# -ne 0 ]]; then
  printf 'usage: %s [--vulkan]\n' "$0" >&2
  exit 2
fi
