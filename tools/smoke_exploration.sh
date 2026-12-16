#!/usr/bin/env bash
# Local opt-in only. Never clear, uninstall, replace, or change display configuration.
set -euo pipefail
[[ ${VESPER_EXPLORATION_DISPOSABLE_EMULATOR:-} == 1 && $# == 3 ]] || {
  echo 'Usage on fresh QEMU: VESPER_EXPLORATION_DISPOSABLE_EMULATOR=1 smoke_exploration.sh SCENARIO ARTIFACT_DIR NEW_EVIDENCE_DIR' >&2
  exit 2
}
scenario=$1
case "$scenario" in
  heldBuildTouch) marker=HELD_BUILD_TOUCH_SMOKE_PASS ;;
  focusedTrailmark) marker=FOCUSED_TRAILMARK_NATIVE_SMOKE_PASS ;;
  *) echo 'Choose heldBuildTouch or focusedTrailmark' >&2; exit 2 ;;
esac
source "$(dirname "${BASH_SOURCE[0]}")/smoke_emulator_target.sh"
pin_disposable_emulator
pkg=com.shamelessabyss.vesperwake
in=$(realpath -e -- "$2")
out=$3
app=Vesperwake-debug.apk
test=Vesperwake-instrumentation.apk
for name in "$app" "$test" SHA256SUMS.txt; do
  [[ -f "$in/$name" && ! -L "$in/$name" ]] || { echo "Missing regular artifact: $name" >&2; exit 2; }
done
(
  cd -- "$in"
  for name in "$app" "$test"; do
    awk -v name="$name" 'NF == 2 && length($1) == 64 && $1 !~ /[^0-9a-fA-F]/ && ($2 == name || $2 == "*" name) { print $1 "  " name; n++ } END { if (n != 1) exit 1 }' SHA256SUMS.txt |
      sha256sum --strict --check -
  done
)
pinned_adb() { adb -s "$ANDROID_SERIAL" "$@"; }
installed=$(pinned_adb shell pm list packages -u "$pkg" | tr -d '\r')
if grep -Eq '^package:com\.shamelessabyss\.vesperwake(\.|$)' <<<"$installed"; then
  echo 'Existing standard, test, or preview Vesperwake package detected; refusing without changing it.' >&2
  exit 2
fi
mkdir -- "$out" # evidence must be a new directory
pinned_adb install "$in/$app"
pinned_adb install -t "$in/$test"
pinned_adb shell input keyevent KEYCODE_WAKEUP
pinned_adb shell wm dismiss-keyguard
if ! timeout 165s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e scenario "$scenario" -e geometry compact "$pkg.test/$pkg.GenesisSmoke" |
    tee "$out/instrumentation.txt" ||
    ! grep -Fxq "$marker" < <(tr -d '\r' < "$out/instrumentation.txt") ||
    ! grep -Fxq 'INSTRUMENTATION_CODE: -1' < <(tr -d '\r' < "$out/instrumentation.txt"); then
  pinned_adb logcat -d -t 1000 > "$out/logcat.txt" || true
  exit 1
fi
echo "Exploration smoke passed ($scenario); evidence: $out/instrumentation.txt"
