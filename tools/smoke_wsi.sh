#!/usr/bin/env bash
set -euo pipefail
pkg=com.shamelessabyss.vesperwake.wsi
tools_dir=$(dirname "${BASH_SOURCE[0]}")
source "$tools_dir/smoke_emulator_target.sh"
pin_disposable_emulator
adb -s "$ANDROID_SERIAL" install -r evidence/WSI-debug.apk
adb -s "$ANDROID_SERIAL" install -r -t evidence/WSI-instrumentation.apk
adb -s "$ANDROID_SERIAL" shell input keyevent KEYCODE_WAKEUP
adb -s "$ANDROID_SERIAL" shell wm dismiss-keyguard
cleanup() {
    # Runner diagnostics are separate from the instrumented render outputs below.
    adb -s "$ANDROID_SERIAL" exec-out screencap -p > evidence/runner-last-screen.png || true
    adb -s "$ANDROID_SERIAL" logcat -d -t 1000 > evidence/runner-logcat.txt || true
    adb -s "$ANDROID_SERIAL" shell wm size reset || true
    adb -s "$ANDROID_SERIAL" shell wm density reset || true
}
# Register rollback before changing viewport geometry, even if a subsequent command fails.
trap cleanup EXIT
# Disposable CI emulator only. Preserve effective dp while cutting software GPU load.
adb -s "$ANDROID_SERIAL" shell wm size 540x1200
adb -s "$ANDROID_SERIAL" shell wm density 210
adb -s "$ANDROID_SERIAL" shell am start -W -a android.settings.SETTINGS
adb -s "$ANDROID_SERIAL" shell am force-stop com.android.launcher3
sleep 3

capture_png() {
    local name=$1 staged
    staged=$(mktemp "evidence/.${name}.XXXXXX")
    if adb -s "$ANDROID_SERIAL" exec-out run-as "$pkg" cat "files/$name" > "$staged" &&
       python3 "$tools_dir/verify_android_capture_png.py" "$staged"; then
        mv -T -- "$staged" "evidence/$name"
    else
        rm -f -- "$staged"
        return 1
    fi
}

timeout 120s adb -s "$ANDROID_SERIAL" shell am instrument -w -r "$pkg.test/com.shamelessabyss.vesperwake.WsiSmoke" | tee evidence/preview-log.txt
grep -Eq 'WSI_(VISIBLE_FRAME|TEXTURE_PROVEN)' evidence/preview-log.txt
grep -q 'INSTRUMENTATION_CODE: -1' evidence/preview-log.txt
capture_png wsi-texture.png
if grep -q 'WSI_VISIBLE_FRAME' evidence/preview-log.txt; then
    capture_png wsi-preview.png
fi
timeout 150s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e atlas yes "$pkg.test/com.shamelessabyss.vesperwake.WsiSmoke" | tee evidence/atlas-log.txt
grep -Eq 'WSI_ATLAS_(VISIBLE|TEXTURE)' evidence/atlas-log.txt
grep -q 'INSTRUMENTATION_CODE: -1' evidence/atlas-log.txt
capture_png wsi-atlas-texture.png
adb -s "$ANDROID_SERIAL" exec-out run-as "$pkg" cat files/wsi-atlas-gpu.rgba > evidence/wsi-atlas-gpu.rgba
if grep -q WSI_ATLAS_VISIBLE evidence/atlas-log.txt; then
    capture_png wsi-atlas-preview.png
fi
python3 tests/terrain_atlas_reference.py evidence/wsi-atlas-expected.rgba
cmp evidence/wsi-atlas-expected.rgba evidence/wsi-atlas-gpu.rgba
sha256sum evidence/wsi-atlas-expected.rgba evidence/wsi-atlas-gpu.rgba > evidence/atlas-sha256.txt
timeout 150s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e strata yes "$pkg.test/com.shamelessabyss.vesperwake.WsiSmoke" | tee evidence/strata-log.txt
grep -q 'WSI_STRATA_TEXTURE:' evidence/strata-log.txt
grep -q 'INSTRUMENTATION_CODE: -1' evidence/strata-log.txt
capture_png wsi-strata-texture.png
adb -s "$ANDROID_SERIAL" exec-out run-as "$pkg" cat files/wsi-strata-gpu.rgba > evidence/wsi-strata-gpu.rgba
strata_ref=$(mktemp)
trap 'rm -f -- "$strata_ref"; cleanup' EXIT
c++ -std=c++20 -Wall -Wextra -Werror -O2 tests/eidolith_strata.cpp -o "$strata_ref"
"$strata_ref" > evidence/wsi-strata-expected.rgba
cmp evidence/wsi-strata-expected.rgba evidence/wsi-strata-gpu.rgba
if cmp -s evidence/wsi-atlas-gpu.rgba evidence/wsi-strata-gpu.rgba; then exit 1; fi
sha256sum evidence/wsi-strata-expected.rgba evidence/wsi-strata-gpu.rgba > evidence/strata-sha256.txt
adb -s "$ANDROID_SERIAL" shell input keyevent KEYCODE_BACK
adb -s "$ANDROID_SERIAL" shell am start -W -n "$pkg/com.shamelessabyss.vesperwake.MainActivity"
adb -s "$ANDROID_SERIAL" shell pidof "$pkg" | grep -Eq '[0-9]'
