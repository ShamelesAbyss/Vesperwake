#!/usr/bin/env bash
set -euo pipefail
pkg=com.shamelessabyss.vesperwake
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]] || { echo 'A named disposable emulator is required'; exit 2; }
qemu=$(adb -s "$serial" shell getprop ro.kernel.qemu | tr -d '\r')
boot=$(adb -s "$serial" shell getprop ro.boot.qemu | tr -d '\r')
[[ "$qemu" == 1 || "$boot" == 1 ]] || { echo 'Refusing to touch non-emulator app data'; exit 2; }
adb -s "$serial" shell pm path "$pkg" | grep -F 'package:'
adb -s "$serial" shell pm path "$pkg.test" | grep -F 'package:'
# Intentional removal of test data only on the hard-gated disposable Android emulator.
adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
mkdir -p evidence
if ! timeout 175s adb -s "$serial" shell am instrument -w -r -e scenario packQuiet -e geometry compact \
    "$pkg.test/$pkg.GenesisSmoke" | tee evidence/shore-pack-quiet.txt \
    || ! grep -Fxq PACK_QUIET_SMOKE_PASS evidence/shore-pack-quiet.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/shore-pack-quiet.txt; then
  adb -s "$serial" logcat -d -t 1200 > evidence/shore-pack-quiet-logcat.txt || true
  exit 1
fi
