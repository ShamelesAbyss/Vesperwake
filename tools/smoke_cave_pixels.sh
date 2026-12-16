#!/usr/bin/env bash
set -euo pipefail
[[ ${VESPER_CAVE_DISPOSABLE_EMULATOR:-} == 1 ]] || {
  echo 'Opt in on a fresh disposable QEMU emulator with VESPER_CAVE_DISPOSABLE_EMULATOR=1.' >&2
  exit 2
}
source "$(dirname "${BASH_SOURCE[0]}")/smoke_emulator_target.sh"
pin_disposable_emulator
pkg=com.shamelessabyss.vesperwake
out=evidence/cave
installed=$(adb -s "$ANDROID_SERIAL" shell pm list packages "$pkg" | tr -d '\r')
if grep -Fxq "package:$pkg" <<<"$installed" || grep -Fxq "package:$pkg.test" <<<"$installed"; then
  echo 'Cave proof requires a fresh emulator; no installed Vesperwake app was changed.' >&2
  exit 2
fi
(cd evidence; sha256sum --strict -c SHA256SUMS.txt)
mkdir "$out"  # never label an earlier capture as this run's evidence
adb -s "$ANDROID_SERIAL" install evidence/Vesperwake-debug.apk
adb -s "$ANDROID_SERIAL" install -t evidence/Vesperwake-instrumentation.apk
adb -s "$ANDROID_SERIAL" shell input keyevent KEYCODE_WAKEUP
adb -s "$ANDROID_SERIAL" shell wm dismiss-keyguard
trap 'adb -s "$ANDROID_SERIAL" shell wm size reset || true; adb -s "$ANDROID_SERIAL" shell wm density reset || true' EXIT
adb -s "$ANDROID_SERIAL" shell wm size 540x1200
adb -s "$ANDROID_SERIAL" shell wm density 210
adb -s "$ANDROID_SERIAL" shell am start -W -a android.settings.SETTINGS
adb -s "$ANDROID_SERIAL" shell am force-stop com.android.launcher3
if ! timeout 150s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e scenario caveVisual -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee "$out/instrumentation.txt" ||
   ! grep -Fq CAVE_PIXEL_PROOF_PASS "$out/instrumentation.txt" ||
   ! grep -Fq 'INSTRUMENTATION_CODE: -1' "$out/instrumentation.txt"; then
  adb -s "$ANDROID_SERIAL" logcat -d -t 1000 > "$out/logcat.txt" || true
  exit 1
fi
adb -s "$ANDROID_SERIAL" exec-out run-as "$pkg" cat files/genesis-cave-actual.png > "$out/verified.partial"
python3 "$(dirname "${BASH_SOURCE[0]}")/verify_android_capture_png.py" "$out/verified.partial"
mv "$out/verified.partial" "$out/lanternfen-cave.png"
(cd "$out"; sha256sum lanternfen-cave.png > SHA256SUMS.txt)
