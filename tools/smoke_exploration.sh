#!/usr/bin/env bash
# Local opt-in only. Never clear, uninstall, replace, or change display configuration.
set -euo pipefail
[[ ${VESPER_EXPLORATION_DISPOSABLE_EMULATOR:-} == 1 && $# == 3 ]] || {
  echo 'Usage on fresh QEMU: VESPER_EXPLORATION_DISPOSABLE_EMULATOR=1 smoke_exploration.sh SCENARIO ARTIFACT_DIR NEW_EVIDENCE_DIR' >&2
  exit 2
}
scenario=$1
scope=measured-world-viewport
case "$scenario" in
  heldBuildTouch) marker=HELD_BUILD_TOUCH_SMOKE_PASS ;;
  focusedTrailmark) marker=FOCUSED_TRAILMARK_NATIVE_SMOKE_PASS ;;
  miningStatusA11y) marker=MINING_STATUS_A11Y_SMOKE_PASS ;;
  trailCampCanvas) marker=TRAIL_CAMP_NATIVE_CANVAS_PASS; scope=detached-native-fixture ;;
  rainfrontCanvas) marker=RAINFRONT_NATIVE_CANVAS_PASS; scope=detached-native-fixture ;;
  portableDocumentContract) marker=PORTABLE_DOCUMENT_CONTRACT_SMOKE_PASS; scope=detached-native-fixture ;;
  fieldControlsDetached) marker=FIELD_CONTROLS_DETACHED_NATIVE_PASS; scope=detached-native-fixture ;;
  campFootprintCanvas) marker=CAMP_FOOTPRINT_NATIVE_CANVAS_PASS; scope=detached-native-fixture ;;
  controlsVisibilityPreset) marker=CONTROLS_VISIBILITY_PRESET_NATIVE_PASS; scope=detached-native-fixture ;;
  surveySealPanel) marker=SURVEY_SEAL_PANEL_PASS; scope=detached-native-fixture ;;
  fieldActorsCanvas) marker=FIELD_ACTORS_CANVAS_PASS; scope=detached-native-fixture ;;
  surveyorStrideCanvas) marker=SURVEYOR_STRIDE_CANVAS_PASS; scope=detached-native-fixture ;;
  mosskipperCanvas) marker=MOSSKIPPER_CANVAS_PASS; scope=detached-native-fixture ;;
  *)
    echo 'Unknown exploration scenario. Choose heldBuildTouch, focusedTrailmark, miningStatusA11y, trailCampCanvas, rainfrontCanvas, portableDocumentContract, fieldControlsDetached, campFootprintCanvas, controlsVisibilityPreset, surveySealPanel, fieldActorsCanvas, surveyorStrideCanvas, or mosskipperCanvas.' >&2
    exit 2 ;;
esac
geometry=${VESPER_EXPLORATION_GEOMETRY:-observed}
case "$geometry" in
  observed|compact|wide) ;;
  *) echo 'Expected observed, compact, or wide exploration geometry' >&2; exit 2 ;;
esac
if [[ "$scope" == detached-native-fixture && "$geometry" != observed ]]; then
  echo 'Detached tests do not measure an active viewport; remove the geometry assertion.' >&2
  exit 2
fi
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
[[ $(stat -c %s -- "$in/SHA256SUMS.txt") -le 16384 ]] || {
  echo 'Exploration checksum manifest too large.' >&2; exit 2
}
pinned_adb() { adb -s "$ANDROID_SERIAL" "$@"; }
reject_existing_game() {
  local installed
  installed=$(pinned_adb shell pm list packages -u "$pkg" | tr -d '\r')
  if grep -Eq '^package:com\.shamelessabyss\.vesperwake(\.|$)' <<<"$installed"; then
    echo 'Existing standard, test, or preview Vesperwake package detected; refusing without changing it.' >&2
    exit 2
  fi
}
reject_existing_game
mkdir -m 700 -- "$out" # evidence must be a new directory
mkdir -m 700 -- "$out/apk-pair"
staged=$(realpath -e -- "$out/apk-pair")
# Verify the same private snapshot that adb will use, not mutable build output paths.
# Read at most the shared 64 MiB APK limit + one byte per source.
for name in "$app" "$test"; do
  head -c 67108865 -- "$in/$name" > "$staged/$name"
done
(
  cd -- "$staged"
  for name in "$app" "$test"; do
    awk -v name="$name" 'NF == 2 && length($1) == 64 && $1 !~ /[^0-9a-fA-F]/ && ($2 == name || $2 == "*" name) { print $1 "  " name; n++ } END { if (n != 1) exit 1 }' "$in/SHA256SUMS.txt" |
      sha256sum --strict --check -
  done
)
sdk=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}
build_tools=${VESPER_EXPLORATION_BUILD_TOOLS:-${sdk:+$sdk/build-tools/35.0.0}}
[[ -n "$build_tools" && -x "$build_tools/aapt" && -x "$build_tools/apksigner" ]] || {
  echo 'Android SDK build-tools 35.0.0 are required to verify the APK pair; no APK installed.' >&2
  exit 2
}
python3 "$(dirname "${BASH_SOURCE[0]}")/verify_exploration_apks.py"   "$staged/$app" "$staged/$test" --build-tools "$build_tools" > "$out/apk-pair.json"
# Close the long verification window before accessing disposable application state.
pin_disposable_emulator
reject_existing_game
pinned_adb install "$staged/$app"
pinned_adb install -t "$staged/$test"
pinned_adb shell input keyevent KEYCODE_WAKEUP
pinned_adb shell wm dismiss-keyguard
verify_viewport_witness() {
  if [[ "$scope" == detached-native-fixture ]]; then
    # A detached bitmap or Intent check cannot qualify fold or active gameplay geometry.
    ! grep -q '^INSTRUMENTATION_STATUS: stage=exploration-viewport-' "$out/instrumentation.txt"
    return
  fi
  tr -d '\r' < "$out/instrumentation.txt" | awk -v want="$geometry" '
    /^INSTRUMENTATION_STATUS: stage=exploration-viewport-/ {
      sub(/^INSTRUMENTATION_STATUS: stage=exploration-viewport-/,"")
      if($0 !~ /^(begin|end)-(compact|wide|portrait|square)-[1-9][0-9]*x[1-9][0-9]*-sw[1-9][0-9]*-dpi[1-9][0-9]*$/) exit 1
      n=split($0,p,"-"); split(p[3],axis,"x")
      width=axis[1]+0; height=axis[2]+0; dp=substr(p[4],3)+0
      actual=width>height ? "wide" : (width==height ? "square" : (dp<600 ? "compact" : "portrait"))
      if(n!=5 || actual!=p[2] || (want!="observed" && actual!=want)) exit 1
      if((p[1]=="end" && seen["begin"]!=1) || ++seen[p[1]]!=1) exit 1
      value[p[1]]=p[2] "-" p[3] "-" p[4] "-" p[5]
    }
    END { if(seen["begin"]!=1 || seen["end"]!=1 || value["begin"]!=value["end"]) exit 1 }
  '
}
if ! timeout 165s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e scenario "$scenario" -e geometry "$geometry" "$pkg.test/$pkg.GenesisSmoke" |
    tee "$out/instrumentation.txt" ||
    ! grep -Fxq "$marker" < <(tr -d '\r' < "$out/instrumentation.txt") ||
    ! verify_viewport_witness ||
    ! grep -Fxq 'INSTRUMENTATION_CODE: -1' < <(tr -d '\r' < "$out/instrumentation.txt"); then
  pinned_adb logcat -d -t 1000 > "$out/logcat.txt" || true
  exit 1
fi
printf '%s\n' "$scope" > "$out/evidence-scope.txt"
echo "Exploration smoke passed ($scenario; $scope); evidence: $out/instrumentation.txt"
