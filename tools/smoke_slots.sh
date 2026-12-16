#!/usr/bin/env bash
set -euo pipefail
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]] || { echo 'A disposable emulator is required; no package data was cleared' >&2; exit 2; }
export ANDROID_SERIAL="$serial"
ns=com.shamelessabyss.vesperwake
pkg="${VESPER_TEST_PACKAGE:-$ns}"
case "$pkg" in
  "$ns"|"$ns.preview.genesis") ;;
  *) echo 'Unexpected Android smoke package' >&2; exit 1 ;;
esac
# Disposable test emulator only. Normal smoke runs separately with standard behavior.
adb shell am start -W -a android.settings.SETTINGS
adb shell am force-stop com.android.launcher3
adb shell pm clear "$pkg" | grep -q Success
adb shell wm size 540x1200
adb shell wm density 210
trap 'adb shell wm size reset || true; adb shell wm density reset || true' EXIT
if ! timeout 210s adb shell am instrument -w -r -e scenario slots -e geometry compact "$pkg.test/$ns.GenesisSmoke" | tee evidence/world-slot.txt \
  || ! grep -q 'WORLD_SLOTS_SMOKE_PASS' evidence/world-slot.txt \
  || ! grep -q 'INSTRUMENTATION_CODE: -1' evidence/world-slot.txt; then
  adb logcat -d -t 1200 > evidence/world-slot-failure-log.txt || true
  adb exec-out run-as "$pkg" cat files/genesis-world-slots-failure.png > evidence/world-slot-failure.png || true
  exit 1
fi
adb exec-out run-as "$pkg" cat files/genesis-world-slots.png > evidence/world-slot.png
file evidence/world-slot.png | grep -q 'PNG image'
