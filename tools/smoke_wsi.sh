#!/usr/bin/env bash
set -euo pipefail
pkg=com.shamelessabyss.vesperwake.wsi
adb install -r evidence/WSI-debug.apk
adb install -r -t evidence/WSI-instrumentation.apk
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
# Disposable CI emulator only. Preserve effective dp while cutting software GPU load.
adb shell wm size 540x1200
adb shell wm density 210
adb shell am start -W -a android.settings.SETTINGS
adb shell am force-stop com.android.launcher3
sleep 3
cleanup() {
    adb exec-out screencap -p > evidence/runner-last-screen.png || true
    adb logcat -d -t 1000 > evidence/runner-logcat.txt || true
    adb shell wm size reset || true
    adb shell wm density reset || true
}
trap cleanup EXIT
timeout 120s adb shell am instrument -w -r "$pkg.test/com.shamelessabyss.vesperwake.WsiSmoke" | tee evidence/preview-log.txt
grep -Eq 'WSI_(VISIBLE_FRAME|TEXTURE_PROVEN)' evidence/preview-log.txt
grep -q 'INSTRUMENTATION_CODE: -1' evidence/preview-log.txt
adb exec-out run-as "$pkg" cat files/wsi-texture.png > evidence/wsi-texture.png
file evidence/wsi-texture.png | grep -q 'PNG image'
if grep -q 'WSI_VISIBLE_FRAME' evidence/preview-log.txt; then
    adb exec-out run-as "$pkg" cat files/wsi-preview.png > evidence/wsi-preview.png
    file evidence/wsi-preview.png | grep -q 'PNG image'
fi
timeout 150s adb shell am instrument -w -r -e atlas yes "$pkg.test/com.shamelessabyss.vesperwake.WsiSmoke" | tee evidence/atlas-log.txt
grep -Eq 'WSI_ATLAS_(VISIBLE|TEXTURE)' evidence/atlas-log.txt
grep -q 'INSTRUMENTATION_CODE: -1' evidence/atlas-log.txt
adb exec-out run-as "$pkg" cat files/wsi-atlas-texture.png > evidence/wsi-atlas-texture.png
adb exec-out run-as "$pkg" cat files/wsi-atlas-gpu.rgba > evidence/wsi-atlas-gpu.rgba
file evidence/wsi-atlas-texture.png | grep -q 'PNG image'
if grep -q WSI_ATLAS_VISIBLE evidence/atlas-log.txt; then
    adb exec-out run-as "$pkg" cat files/wsi-atlas-preview.png > evidence/wsi-atlas-preview.png
    file evidence/wsi-atlas-preview.png | grep -q 'PNG image'
fi
python3 tests/terrain_atlas_reference.py evidence/wsi-atlas-expected.rgba
cmp evidence/wsi-atlas-expected.rgba evidence/wsi-atlas-gpu.rgba
sha256sum evidence/wsi-atlas-expected.rgba evidence/wsi-atlas-gpu.rgba > evidence/atlas-sha256.txt
adb shell input keyevent KEYCODE_BACK
adb shell am start -W -n "$pkg/com.shamelessabyss.vesperwake.MainActivity"
adb shell pidof "$pkg" | grep -Eq '[0-9]'
