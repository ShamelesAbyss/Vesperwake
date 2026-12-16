#!/usr/bin/env bash
set -euo pipefail
ns=com.shamelessabyss.vesperwake
preview=$ns.preview.genesis
[[ "${VESPER_TEST_PACKAGE:-}" == "$preview" ]]
# The action runs on a disposable hosted emulator only.
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]] || { echo 'A disposable emulator is required; no package data was cleared' >&2; exit 2; }
export ANDROID_SERIAL="$serial"
cp evidence/Vesperwake-debug.apk evidence/Preview-debug.apk
cp evidence/Vesperwake-instrumentation.apk evidence/Preview-instrumentation.apk
cp evidence/SHA256SUMS.txt evidence/SHA256SUMS.preview.txt
(cd evidence; sha256sum -c SHA256SUMS.standard.txt)
sed 's/  Standard-/  Vesperwake-/' evidence/SHA256SUMS.standard.txt > evidence/SHA256SUMS.txt
cp evidence/Standard-debug.apk evidence/Vesperwake-debug.apk
cp evidence/Standard-instrumentation.apk evidence/Vesperwake-instrumentation.apk
VESPER_TEST_PACKAGE="$ns" bash tools/smoke_android.sh
adb shell am force-stop "$ns"
adb exec-out run-as "$ns" cat files/vesperwake-world-v1.bin > evidence/standard-original.bin
test -s evidence/standard-original.bin
cp evidence/SHA256SUMS.preview.txt evidence/SHA256SUMS.txt
cp evidence/Preview-debug.apk evidence/Vesperwake-debug.apk
cp evidence/Preview-instrumentation.apk evidence/Vesperwake-instrumentation.apk
bash tools/smoke_android.sh
if [[ "${VESPER_TEST_GEOMETRY:-}" == compact ]]; then
  bash tools/smoke_slots.sh
  bash tools/smoke_optional_input.sh
fi
adb shell pm path "$ns" | grep -Fq package:
adb shell pm path "$preview" | grep -Fq package:
adb exec-out run-as "$ns" cat files/vesperwake-world-v1.bin > evidence/standard-final.bin
cmp evidence/standard-original.bin evidence/standard-final.bin
sha256sum evidence/standard-original.bin evidence/standard-final.bin > evidence/coexistence.txt
printf '%s\n' 'BASE GAME AND PREVIEW COEXIST; ORIGIN SAVE BYTES IDENTICAL' >> evidence/coexistence.txt
