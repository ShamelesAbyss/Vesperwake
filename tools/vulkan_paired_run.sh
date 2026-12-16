#!/usr/bin/env bash
# Opt-in host diagnostic only; no dependencies installed, CI or root repository writes.
set -euo pipefail
[[ $# -eq 2 ]] || { echo "usage: vulkan_paired_run.sh REPO NEW_OUTPUT_DIRECTORY" >&2; exit 2; }
: "${VESPER_VULKAN_SDK_USR:?Set to verified local SDK usr directory with bin, include, lib}"
: "${VESPER_VULKAN_LIB:?Set to verified local library directory with loader and driver dependencies}"
: "${VESPER_LAVAPIPE_ICD:?Set to verified CPU-only lavapipe ICD JSON}"
: "${VESPER_KHRONOS_LAYER_DIR:?Set to verified local validation-layer manifest directory}"
repo=$(cd -- "$1" && pwd -P)
tools=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
mkdir -- "$2"
out=$(cd -- "$2" && pwd -P)
sdk="$VESPER_VULKAN_SDK_USR"
lib="$VESPER_VULKAN_LIB"
mkdir "$out/xdg"
chmod 700 "$out/xdg"
export XDG_RUNTIME_DIR="$out/xdg" PYTHONDONTWRITEBYTECODE=1
export VK_DRIVER_FILES="$VESPER_LAVAPIPE_ICD"
export LD_LIBRARY_PATH="$lib"
unset VK_INSTANCE_LAYERS VK_LOADER_DEBUG VK_LAYER_ENABLES VK_LAYER_PATH
python3 "$tools/gen_vulkan_paired.py" "$repo/tests/vulkan_readback.cpp" "$out/paired.cpp"
printf '%s  %s\n' 591ca06b1f67246fc40490fcb083ba5cd51f3f57b3ca0cc9156dfbbcfa62af07 "$repo/app/src/main/cpp/atlas_grid.hpp" | sha256sum -c
"${CXX:-c++}" -std=c++17 -O2 -I"$repo/tests" -I"$sdk/include" \
  "$out/paired.cpp" -L"$lib" -lvulkan -o "$out/paired"
for kind in atlas atlas-batch; do
    shader=terrain_atlas
    [[ "$kind" == atlas ]] || shader=terrain_atlas_batch
    "$sdk/bin/glslangValidator" -V --target-env vulkan1.0 -S comp "$repo/shaders/$shader.comp" -o "$out/$kind.spv"
    "$sdk/bin/spirv-val" --target-env vulkan1.0 "$out/$kind.spv"
done
(cd "$out"; printf '%s\n' \
 'b8d09b3ade82e8200c0480f065bf0f642c544c8175bb994ebb701649c7b3969b  atlas.spv' \
 '8aceb4b0a94c51e2fa45fca393c8f0dd730c829b8fa5bb5d93da1229d99439c1  atlas-batch.spv' | sha256sum -c)
python3 "$tools/vulkan_paired_fixture.py" "$repo" "$out"
read -r -a grids <"$out/grids.txt"
[[ "${#grids[@]}" == 4 ]]
run(){ "$out/paired" "$out/atlas.spv" "$out/atlas-batch.spv" "$1" "${grids[@]}"; }
for trial in 1 2 3; do
    run "$out/oracle.rgba" >"$out/trial$trial.csv" 2>"$out/trial$trial.log"
    grep -F 'PAIRED_PASS exact 16384 bytes' "$out/trial$trial.log"
done
VK_LAYER_PATH="$VESPER_KHRONOS_LAYER_DIR" VK_INSTANCE_LAYERS=VK_LAYER_KHRONOS_validation \
VK_LAYER_ENABLES=VK_VALIDATION_FEATURE_ENABLE_SYNCHRONIZATION_VALIDATION_EXT VK_LOADER_DEBUG=layer \
  run "$out/oracle.rgba" >"$out/validation.csv" 2>"$out/validation.log"
grep -i 'insert instance layer.*VK_LAYER_KHRONOS_validation' "$out/validation.log"
grep -F 'PAIRED_PASS exact 16384 bytes' "$out/validation.log"
if grep -Eqi 'VUID-|Validation Error|SYNC-HAZARD' "$out/validation.log" "$out/validation.csv"; then
    echo 'Validation reported errors; discard the timing comparison.' >&2
    exit 3
fi
python3 - "$out" <<'PY'
from pathlib import Path
import sys
p=Path(sys.argv[1])
x=bytearray((p/'oracle.rgba').read_bytes())
x[8192]^=1
(p/'invalid.rgba').write_bytes(x)
PY
if run "$out/invalid.rgba" >"$out/negative.csv" 2>"$out/negative.log"; then
    echo 'Altered third-layer oracle was accepted.' >&2; exit 3
fi
test "$(wc -l <"$out/negative.csv")" = 1
grep 'qualified bytes diverged' "$out/negative.log"
python3 "$tools/vulkan_paired_stats.py" "$out"/trial?.csv | tee "$out/summary.txt"
