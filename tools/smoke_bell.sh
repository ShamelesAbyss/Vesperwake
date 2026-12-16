#!/usr/bin/env bash
set -euo pipefail
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
export ANDROID_SERIAL="$serial"
pkg=com.shamelessabyss.vesperwake
(cd evidence; sha256sum -c SHA256SUMS.txt)
adb install -r evidence/Vesperwake-debug.apk
adb install -r -t evidence/Vesperwake-instrumentation.apk
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell am start -W -a android.settings.SETTINGS
adb shell am force-stop com.android.launcher3
adb shell pm clear "$pkg" | grep -q Success
adb shell wm size 540x1200
adb shell wm density 210
trap 'adb shell wm size reset || true; adb shell wm density reset || true' EXIT
if ! timeout 180s adb shell am instrument -w -r -e scenario bell -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/real-bell.txt \
  || ! grep -Fq BELL_NATIVE_SMOKE_PASS evidence/real-bell.txt \
  || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/real-bell.txt; then
    adb logcat -d -t 1500 > evidence/real-bell-logcat.txt || true
    adb exec-out run-as "$pkg" cat files/genesis-bell-failure.png > evidence/real-bell-failure.png || true
    exit 1
fi
adb exec-out run-as "$pkg" cat files/genesis-bell-quiet.png > evidence/real-bell-quiet.png
file evidence/real-bell-quiet.png | grep -q 'PNG image'
