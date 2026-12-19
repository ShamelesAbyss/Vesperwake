#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
GRADLE_BIN="${GRADLE:-gradle}"
OUT="$ROOT/build/expedition-live-profile"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

"$GRADLE_BIN" :core:checkExpeditionLivePath :core:profileExpeditionLivePath --no-daemon
count="$(find "$OUT" -maxdepth 1 -name '*.ews' | wc -l)"
[[ "$count" -eq 27 ]] || { echo "expected 27 Expedition frames, found $count" >&2; exit 1; }

# PR #149 removed this internal decoder header. Reuse the exact pinned copy from
# its preceding engine commit as a test dependency; do not modify the EWS1 contract.
git show 6d83953408be9104bbfea49b185689578e161a66:app/src/main/cpp/eidolith_vulkan_ews1.hpp \
  > "$TMP/eidolith_vulkan_ews1.hpp"
g++ -std=c++17 -O2 -I"$TMP" tests/expedition.cpp -o "$TMP/expedition"
python3 - "$ROOT" "$OUT/assets.bin" <<'PY'
import sys
from pathlib import Path
from PIL import Image
root=Path(sys.argv[1]); out=Path(sys.argv[2])
parts=[Image.open(root/'app/src/main/assets/prisma'/(name+'_atlas.png')).convert('RGBA').tobytes()
       for name in ('terrain','surveyor')]
out.write_bytes(b''.join(parts))
PY
mapfile -t frames < <(find "$OUT" -maxdepth 1 -name '*.ews' -printf '%f\n' \
  | sed 's/\.ews$//' | sort | sed "s#^#$OUT/#")
"$TMP/expedition" "$OUT/assets.bin" "${frames[@]}"

if [[ "${RUN_VULKAN:-1}" == "1" ]]; then
  command -v glslc >/dev/null || { echo "glslc is required for RUN_VULKAN=1" >&2; exit 1; }
  glslc -fshader-stage=compute shaders/expedition.comp -o "$TMP/expedition.spv"
  PYTHONPATH="$ROOT/tests${PYTHONPATH:+:$PYTHONPATH}" \
    python3 tests/expedition_vulkan_profile.py "$OUT" "$TMP/expedition.spv"
fi
