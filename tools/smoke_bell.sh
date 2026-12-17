#!/usr/bin/env bash
set -euo pipefail
bell_adb() { timeout --kill-after=3s 35s adb "$@"; }
bell_diagnostic() { timeout --kill-after=2s 8s adb "$@"; }
serial=$(bell_adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
export ANDROID_SERIAL="$serial"
pkg=com.shamelessabyss.vesperwake
qemu=$(bell_adb shell getprop ro.kernel.qemu | tr -d '\r')
boot=$(bell_adb shell getprop ro.boot.qemu | tr -d '\r')
[[ "$qemu" == 1 || "$boot" == 1 ]] || exit 2
(cd evidence; sha256sum -c SHA256SUMS.txt)
bell_adb install -r evidence/Vesperwake-debug.apk
bell_adb install -r -t evidence/Vesperwake-instrumentation.apk
bell_adb shell input keyevent KEYCODE_WAKEUP
bell_adb shell wm dismiss-keyguard
bell_adb shell pm clear "$pkg" | grep -Fxq Success
trap 'bell_diagnostic shell wm size reset || true; bell_diagnostic shell wm density reset || true' EXIT
bell_adb shell wm size 540x1200
bell_adb shell wm density 210
# Follow the compact Foundation sequence: settle the guest display first,
# then avoid the launcher widget overlay before the real game takes focus.
bell_adb shell am start -W -a android.settings.SETTINGS
bell_adb shell am force-stop com.android.launcher3
sleep 3
if ! timeout --kill-after=5s 180s adb shell am instrument -w -r -e scenario bell -e geometry compact "$pkg.test/$pkg.GenesisSmoke" 2>&1 | tee evidence/real-bell.txt \
  || ! grep -Fq BELL_NATIVE_SMOKE_PASS evidence/real-bell.txt \
  || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/real-bell.txt; then
    bell_diagnostic logcat -d -t 1500 > evidence/real-bell-logcat.txt || true
    bell_diagnostic shell dumpsys window windows > evidence/real-bell-windows.txt || true
    bell_diagnostic exec-out screencap -p > evidence/real-bell-failure.png || true
    exit 1
fi
bell_adb exec-out run-as "$pkg" cat files/genesis-bell-quiet.png > evidence/real-bell-quiet.png
file evidence/real-bell-quiet.png | grep -q 'PNG image'
