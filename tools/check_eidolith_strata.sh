#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
mapfile -t icds < <(find /usr/share/vulkan/icd.d -maxdepth 1 -name 'lvp_icd*.json' -print)
test "${#icds[@]}" -eq 1
export VK_DRIVER_FILES="${icds[0]}"
export VK_INSTANCE_LAYERS=VK_LAYER_KHRONOS_validation
glslangValidator -V --target-env vulkan1.0 shaders/eidolith_strata.comp -o "$scratch/strata.spv"
spirv-val --target-env vulkan1.0 "$scratch/strata.spv"
c++ -std=c++17 -Wall -Wextra -Werror -Wno-missing-field-initializers tests/vulkan_readback.cpp -lvulkan -o "$scratch/readback"
c++ -std=c++17 -Wall -Wextra -Werror -O2 tests/eidolith_strata.cpp -o "$scratch/reference"
"$scratch/reference" > "$scratch/expected.rgba"
timeout 20s "$scratch/readback" "$scratch/strata.spv" "$scratch/expected.rgba"
# Deterministic edge, mixed adjacency, bad material codes and emissive neighborhoods.
for grid in 00000000000000000000000000000000 04040404040404040404040404040404 \
            000102030405060708090a0b0c0d0e0f 00000000000400000000000000000000 \
            050403020103010004030201ff000004 01010101020202020303030304040404; do
  "$scratch/reference" "$grid" > "$scratch/expected.rgba"
  timeout 20s "$scratch/readback" "$scratch/strata.spv" "$scratch/expected.rgba" "$grid"
done
printf '\377' | dd of="$scratch/expected.rgba" bs=1 seek=0 conv=notrunc status=none
set +e
timeout 20s "$scratch/readback" "$scratch/strata.spv" "$scratch/expected.rgba" "$grid" >"$scratch/negative.log" 2>&1
rc=$?
set -e
test "$rc" -eq 1
grep -F 'readback mismatch at byte 0' "$scratch/negative.log"
echo 'EIDOLITH_STRATA_VULKAN_PASS: 7 software GPU grids and corrupted-reference rejection'
