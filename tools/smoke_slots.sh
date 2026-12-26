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
# Disposable test emulator only. Normal smoke runs separately with standard behavior.
adb -s "$ANDROID_SERIAL" shell am start -W -a android.settings.SETTINGS
adb -s "$ANDROID_SERIAL" shell am force-stop com.android.launcher3
adb -s "$ANDROID_SERIAL" shell pm clear "$pkg" | grep -q Success
adb -s "$ANDROID_SERIAL" shell wm size 540x1200
adb -s "$ANDROID_SERIAL" shell wm density 210
trap 'adb -s "$ANDROID_SERIAL" shell wm size reset || true; adb -s "$ANDROID_SERIAL" shell wm density reset || true' EXIT
if ! timeout 210s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e scenario slots -e geometry compact "$pkg.test/$ns.GenesisSmoke" | tee evidence/world-slot.txt \
  || ! grep -q 'WORLD_SLOTS_SMOKE_PASS' evidence/world-slot.txt \
  || ! grep -q 'INSTRUMENTATION_CODE: -1' evidence/world-slot.txt; then
  adb -s "$ANDROID_SERIAL" logcat -d -t 1200 > evidence/world-slot-failure-log.txt || true
  adb -s "$ANDROID_SERIAL" exec-out run-as "$pkg" cat files/genesis-world-slots-failure.png > evidence/world-slot-failure.png || true
  exit 1
fi
adb -s "$ANDROID_SERIAL" exec-out run-as "$pkg" cat files/genesis-world-slots.png > evidence/world-slot.png
file evidence/world-slot.png | grep -q 'PNG image'
adb -s "$ANDROID_SERIAL" exec-out run-as "$pkg" cat files/genesis-world-library.png > evidence/world-library.png
file evidence/world-library.png | grep -q 'PNG image'
