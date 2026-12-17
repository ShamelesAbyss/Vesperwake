#!/usr/bin/env bash
set -euo pipefail
ns=com.shamelessabyss.vesperwake
pkg="${VESPER_TEST_PACKAGE:-$ns}"
case "$pkg" in
  "$ns"|"$ns.preview.genesis") ;;
  *) echo 'Unexpected Android smoke package' >&2; exit 1 ;;
esac
source "$(dirname "${BASH_SOURCE[0]}")/smoke_emulator_target.sh"
pin_disposable_emulator
adb -s "$ANDROID_SERIAL" shell am start -W -a android.settings.SETTINGS
adb -s "$ANDROID_SERIAL" shell am force-stop com.android.launcher3
adb -s "$ANDROID_SERIAL" shell pm clear "$pkg" | grep -q Success
adb -s "$ANDROID_SERIAL" shell wm size 540x1200
adb -s "$ANDROID_SERIAL" shell wm density 210
trap 'adb -s "$ANDROID_SERIAL" shell wm size reset || true; adb -s "$ANDROID_SERIAL" shell wm density reset || true' EXIT
if ! timeout 185s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e scenario optionalInput -e geometry compact "$pkg.test/$ns.GenesisSmoke" | tee evidence/optional-input.txt \
    || ! grep -Fq OPTIONAL_INPUT_SMOKE_PASS evidence/optional-input.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/optional-input.txt; then
    adb -s "$ANDROID_SERIAL" logcat -d -t 1200 > evidence/optional-input-logcat.txt || true
    adb -s "$ANDROID_SERIAL" exec-out run-as "$pkg" cat files/optional-input-failure.png > evidence/optional-input-failure.png || true
    exit 1
fi
for item in camera-peek pinch-zoom; do
    adb -s "$ANDROID_SERIAL" exec-out run-as "$pkg" cat "files/optional-$item.png" > "evidence/optional-input-$item.png"
    file "evidence/optional-input-$item.png" | grep -q 'PNG image'
done

# Independent second scenario; clear only the disposable test application as above.
adb -s "$ANDROID_SERIAL" shell am start -W -a android.settings.SETTINGS
adb -s "$ANDROID_SERIAL" shell pm clear "$pkg" | grep -q Success
if ! timeout 155s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e scenario toolbar -e geometry compact "$pkg.test/$ns.GenesisSmoke" | tee evidence/toolbar-crossing.txt \
    || ! grep -Fq TOOLBAR_CROSSING_PASS evidence/toolbar-crossing.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/toolbar-crossing.txt; then
    adb -s "$ANDROID_SERIAL" logcat -d -t 1200 > evidence/optional-input-logcat.txt || true
    exit 1

fi

# Fresh app state for the independent native modal clock check.
adb -s "$ANDROID_SERIAL" shell am start -W -a android.settings.SETTINGS
adb -s "$ANDROID_SERIAL" shell pm clear "$pkg" | grep -q Success
if ! timeout 155s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e scenario modalClock -e geometry compact "$pkg.test/$ns.GenesisSmoke" | tee evidence/modal-clock.txt \
  || ! grep -Fq MODAL_CLOCK_SMOKE_PASS evidence/modal-clock.txt \
  || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/modal-clock.txt; then
  adb -s "$ANDROID_SERIAL" logcat -d -t 1200 > evidence/optional-input-logcat.txt || true
  exit 1
fi
