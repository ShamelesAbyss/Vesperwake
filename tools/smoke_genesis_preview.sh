#!/usr/bin/env bash
set -euo pipefail
ns=com.shamelessabyss.vesperwake
preview=$ns.preview.genesis
[[ "${VESPER_TEST_PACKAGE:-}" == "$preview" ]]
# The action runs on a disposable hosted emulator only.
source "$(dirname "${BASH_SOURCE[0]}")/smoke_emulator_target.sh"
pin_disposable_emulator
cp evidence/Vesperwake-debug.apk evidence/Preview-debug.apk
cp evidence/Vesperwake-instrumentation.apk evidence/Preview-instrumentation.apk
cp evidence/SHA256SUMS.txt evidence/SHA256SUMS.preview.txt
(cd evidence; sha256sum -c SHA256SUMS.standard.txt)
sed 's/  Standard-/  Vesperwake-/' evidence/SHA256SUMS.standard.txt > evidence/SHA256SUMS.txt
cp evidence/Standard-debug.apk evidence/Vesperwake-debug.apk
cp evidence/Standard-instrumentation.apk evidence/Vesperwake-instrumentation.apk
VESPER_TEST_PACKAGE="$ns" bash tools/smoke_android.sh
adb -s "$ANDROID_SERIAL" shell am force-stop "$ns"
adb -s "$ANDROID_SERIAL" exec-out run-as "$ns" cat files/vesperwake-world-v1.bin > evidence/standard-original.bin
test -s evidence/standard-original.bin
cp evidence/SHA256SUMS.preview.txt evidence/SHA256SUMS.txt
cp evidence/Preview-debug.apk evidence/Vesperwake-debug.apk
cp evidence/Preview-instrumentation.apk evidence/Vesperwake-instrumentation.apk
bash tools/smoke_android.sh
if [[ "${VESPER_TEST_GEOMETRY:-}" == compact ]]; then
  bash tools/smoke_slots.sh
  bash tools/smoke_optional_input.sh
  timeout 120s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e scenario eidolithCavernCurtain \
    "$preview.test/$ns.GenesisSmoke" | tee evidence/cavern-curtain-canvas.txt
  grep -Fxq EIDOLITH_CAVERN_CURTAIN_CANVAS_PASS evidence/cavern-curtain-canvas.txt
  grep -Fxq 'INSTRUMENTATION_CODE: -1' evidence/cavern-curtain-canvas.txt
fi
adb -s "$ANDROID_SERIAL" shell pm path "$ns" | grep -Fq package:
adb -s "$ANDROID_SERIAL" shell pm path "$preview" | grep -Fq package:
adb -s "$ANDROID_SERIAL" exec-out run-as "$ns" cat files/vesperwake-world-v1.bin > evidence/standard-final.bin
cmp evidence/standard-original.bin evidence/standard-final.bin
sha256sum evidence/standard-original.bin evidence/standard-final.bin > evidence/coexistence.txt
printf '%s\n' 'BASE GAME AND PREVIEW COEXIST; ORIGIN SAVE BYTES IDENTICAL' >> evidence/coexistence.txt
if [[ "${VESPER_TEST_GEOMETRY:-}" == compact ]]; then
  timeout --kill-after=5s 120s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e scenario eidolithPreviewCreatureAmbient \
    "$preview.test/$ns.GenesisSmoke" | tr -d '\r' | tee evidence/creature-ambient-canvas.txt
  grep -Fxq EIDOLITH_PREVIEW_CREATURE_AMBIENT_CANVAS_PASS evidence/creature-ambient-canvas.txt
  grep -Fxq 'INSTRUMENTATION_CODE: -1' evidence/creature-ambient-canvas.txt
  timeout --kill-after=5s 120s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e scenario eidolithTerrainTileBank \
    "$preview.test/$ns.GenesisSmoke" | tr -d '\r' | tee evidence/eidolith-terrain-tile-bank.txt
  grep -Fxq 'EIDOLITH_TERRAIN_TILE_BANK_PASS: 240 canonical sprites; exact premultiplied RGBA' evidence/eidolith-terrain-tile-bank.txt
  grep -Fxq 'INSTRUMENTATION_CODE: -1' evidence/eidolith-terrain-tile-bank.txt
fi
