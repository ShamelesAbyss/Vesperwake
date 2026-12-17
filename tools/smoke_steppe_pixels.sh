#!/usr/bin/env bash
set -euo pipefail
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
export ANDROID_SERIAL="$serial"
pkg=com.shamelessabyss.vesperwake
mkdir -p evidence/steppe
adb install -r evidence/Vesperwake-debug.apk
adb install -r -t evidence/Vesperwake-instrumentation.apk
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell wm size 540x1200
adb shell wm density 210
trap 'adb shell wm size reset || true; adb shell wm density reset || true' EXIT
adb shell am start -W -a android.settings.SETTINGS
adb shell am force-stop com.android.launcher3
if ! timeout 150s adb shell am instrument -w -r -e scenario steppeVisual -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/steppe/instrumentation.txt \
    || ! grep -Fq STEPPE_TUFT_PIXEL_PROOF_PASS evidence/steppe/instrumentation.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/steppe/instrumentation.txt; then
    adb exec-out run-as "$pkg" cat files/genesis-steppe-actual.png > evidence/steppe/unqualified.png || true
    adb exec-out run-as "$pkg" cat files/genesis-steppe-failure.png > evidence/steppe/fallback.png || true
    adb exec-out run-as "$pkg" cat files/genesis-steppe-pixels.txt > evidence/steppe/actual-pixels.txt || true
    adb logcat -d -t 1000 > evidence/steppe/logcat.txt || true
    exit 1
fi
adb exec-out run-as "$pkg" cat files/genesis-steppe-actual.png > evidence/steppe/vitrial-steppe.png
adb exec-out run-as "$pkg" cat files/genesis-steppe-pixels.txt > evidence/steppe/actual-pixels.txt
file evidence/steppe/vitrial-steppe.png | grep -q 'PNG image'
sha256sum evidence/steppe/vitrial-steppe.png > evidence/steppe/SHA256SUMS.txt
