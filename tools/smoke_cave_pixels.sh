#!/usr/bin/env bash
set -euo pipefail
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
export ANDROID_SERIAL="$serial"
pkg=com.shamelessabyss.vesperwake
mkdir -p evidence/cave
adb install -r evidence/Vesperwake-debug.apk
adb install -r -t evidence/Vesperwake-instrumentation.apk
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell wm size 540x1200
adb shell wm density 210
trap 'adb shell wm size reset || true; adb shell wm density reset || true' EXIT
adb shell am start -W -a android.settings.SETTINGS
adb shell am force-stop com.android.launcher3
if ! timeout 150s adb shell am instrument -w -r -e scenario caveVisual -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/cave/instrumentation.txt \
    || ! grep -Fq CAVE_PIXEL_PROOF_PASS evidence/cave/instrumentation.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/cave/instrumentation.txt; then
    adb exec-out run-as "$pkg" cat files/genesis-cave-actual.png > evidence/cave/unqualified.png || true
    adb logcat -d -t 1000 > evidence/cave/logcat.txt || true
    exit 1
fi
adb exec-out run-as "$pkg" cat files/genesis-cave-actual.png > evidence/cave/lanternfen-cave.png
file evidence/cave/lanternfen-cave.png | grep -q 'PNG image'
sha256sum evidence/cave/lanternfen-cave.png > evidence/cave/SHA256SUMS.txt
