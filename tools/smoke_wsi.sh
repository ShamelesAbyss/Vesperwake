#!/usr/bin/env bash
set -euo pipefail
pkg=com.shamelessabyss.vesperwake
adb install -r evidence/WSI-debug.apk
adb install -r -t evidence/WSI-instrumentation.apk
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
cleanup() {
    adb exec-out screencap -p > evidence/runner-last-screen.png || true
    adb logcat -d -t 1000 > evidence/runner-logcat.txt || true
}
trap cleanup EXIT
timeout 120s adb shell am instrument -w "$pkg.test/$pkg.WsiSmoke" | tee evidence/preview-log.txt
grep -q 'WSI_VISIBLE_FRAME' evidence/preview-log.txt
grep -q 'INSTRUMENTATION_CODE: -1' evidence/preview-log.txt
adb exec-out run-as "$pkg" cat files/wsi-preview.png > evidence/wsi-preview.png
file evidence/wsi-preview.png | grep -q 'PNG image'
adb shell input keyevent KEYCODE_BACK
adb shell am start -W -n "$pkg/.MainActivity"
adb shell pidof "$pkg" | grep -Eq '[0-9]'
