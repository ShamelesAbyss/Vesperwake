#!/usr/bin/env bash
set -euo pipefail
ns=com.shamelessabyss.vesperwake
pkg="${VESPER_TEST_PACKAGE:-$ns}"
case "$pkg" in
  "$ns"|"$ns.preview.genesis") ;;
  *) echo 'Unexpected Android smoke package' >&2; exit 1 ;;
esac
adb shell am start -W -a android.settings.SETTINGS
adb shell am force-stop com.android.launcher3
adb shell pm clear "$pkg" | grep -q Success
adb shell wm size 540x1200
adb shell wm density 210
trap 'adb shell wm size reset || true; adb shell wm density reset || true' EXIT
if ! timeout 185s adb shell am instrument -w -r -e scenario optionalInput -e geometry compact "$pkg.test/$ns.GenesisSmoke" | tee evidence/optional-input.txt \
    || ! grep -Fq OPTIONAL_INPUT_SMOKE_PASS evidence/optional-input.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/optional-input.txt; then
    adb logcat -d -t 1200 > evidence/optional-input-logcat.txt || true
    adb exec-out run-as "$pkg" cat files/optional-input-failure.png > evidence/optional-input-failure.png || true
    exit 1
fi
for item in camera-peek pinch-zoom; do
    adb exec-out run-as "$pkg" cat "files/optional-$item.png" > "evidence/optional-input-$item.png"
    file "evidence/optional-input-$item.png" | grep -q 'PNG image'
done

# Second in-process evidence suite reopens fresh native panels without changing any settings.
if ! timeout 155s adb shell am instrument -w -r -e scenario modalClock -e geometry compact "$pkg.test/$ns.GenesisSmoke" | tee evidence/modal-clock.txt \
  || ! grep -Fq MODAL_CLOCK_SMOKE_PASS evidence/modal-clock.txt \
  || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/modal-clock.txt; then
  adb logcat -d -t 1200 > evidence/optional-input-logcat.txt || true
  exit 1
fi
