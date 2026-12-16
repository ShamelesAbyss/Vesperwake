#!/usr/bin/env bash
set -euo pipefail
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
export ANDROID_SERIAL="$serial"
pkg=com.shamelessabyss.vesperwake
mkdir -p evidence/field-pack
adb install -r evidence/Vesperwake-debug.apk
adb install -r -t evidence/Vesperwake-instrumentation.apk
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell wm size 540x1200
adb shell wm density 210
trap 'adb shell wm size reset || true; adb shell wm density reset || true' EXIT
adb shell am start -W -a android.settings.SETTINGS
adb shell am force-stop com.android.launcher3
if ! timeout 150s adb shell am instrument -w -r -e scenario fieldPack -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/instrumentation.txt \
    || ! grep -Fq FIELD_PACK_ANDROID_PASS evidence/field-pack/instrumentation.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/instrumentation.txt; then
    adb exec-out run-as "$pkg" cat files/genesis-field-pack.png > evidence/field-pack/unqualified.png || true
    adb logcat -d -t 1000 > evidence/field-pack/logcat.txt || true
    exit 1
fi
adb exec-out run-as "$pkg" cat files/genesis-field-pack.png > evidence/field-pack/field-pack.png
adb exec-out run-as "$pkg" cat files/genesis-field-workshop.png > evidence/field-pack/workshop.png
file evidence/field-pack/workshop.png | grep -q 'PNG image'
file evidence/field-pack/field-pack.png | grep -q 'PNG image'
sha256sum evidence/field-pack/field-pack.png evidence/field-pack/workshop.png > evidence/field-pack/SHA256SUMS.txt
