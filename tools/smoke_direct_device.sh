#!/usr/bin/env bash
set -euo pipefail
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
export ANDROID_SERIAL="$serial"
qemu=$(adb shell getprop ro.kernel.qemu | tr -d '\r')
boot=$(adb shell getprop ro.boot.qemu | tr -d '\r')
[[ "$qemu" == 1 || "$boot" == 1 ]]
[[ ${GITHUB_REPOSITORY:-} == ShamelesAbyss/Vesperwake ]]
[[ ${GITHUB_REF:-} == refs/heads/genesis/direct-device-diagnostic ]]
[[ "$(git rev-parse HEAD)" == "$(cat evidence/source.txt)" ]]
pkg=com.shamelessabyss.vesperwake
mkdir -p evidence/direct
VESPER_TEST_GEOMETRY=compact bash tools/smoke_android.sh
cp evidence/{gameplay.png,dual-stick.png,instrumentation.txt} evidence/direct/
# The compact helper resets emulator geometry on successful or failed exit.
adb shell wm size 540x1200
adb shell wm density 210
trap 'adb shell wm size reset || true; adb shell wm density reset || true' EXIT
adb shell am start -W -a android.settings.SETTINGS
adb shell am force-stop com.android.launcher3
run() {
  local scenario=$1 marker=$2 image=${3:-}
  adb shell pm clear "$pkg" | grep -Fx Success
  if ! timeout 145s adb shell am instrument -w -r -e scenario "$scenario" -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee "evidence/direct/$scenario.txt" \
      || ! grep -Fxq "$marker" "evidence/direct/$scenario.txt" \
      || ! grep -Fq 'INSTRUMENTATION_CODE: -1' "evidence/direct/$scenario.txt"; then
    adb logcat -d -t 1000 > "evidence/direct/$scenario-logcat.txt" || true
    return 1
  fi
  if [[ -n "$image" ]]; then
    adb exec-out run-as "$pkg" cat "files/$image" > "evidence/direct/$image"
    file "evidence/direct/$image" | grep -q 'PNG image'
  fi
}
run fieldPack FIELD_PACK_ANDROID_PASS genesis-field-workshop.png
run earnedBatch EARNED_BATCH_SMOKE_PASS genesis-earned-batch.png
run surveyEntry SURVEY_ENTRY_NATIVE_SMOKE_PASS genesis-survey-table-dev.png
run surveyPanel SURVEY_PANEL_NATIVE_SMOKE_PASS
(
 cd evidence/direct
 sha256sum -- *.png *.txt > SHA256SUMS.txt
 sha256sum --strict --check SHA256SUMS.txt
)
