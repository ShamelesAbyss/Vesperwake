#!/usr/bin/env bash
# Run only in a disposable Android emulator. Uses the player package and a separate driver.
set -euo pipefail
app=com.shamelessabyss.vesperwake.qa.river
ns=com.shamelessabyss.vesperwake
serial="$(adb get-serialno)"
[[ "$serial" =~ ^emulator-[0-9]+$ && "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
export ANDROID_SERIAL="$serial"
mkdir -p river-evidence
git log -1 --format='%H %T %P' >river-evidence/source.txt
if git rev-parse --verify --quiet 'HEAD^2^{tree}' >>river-evidence/source.txt; then echo 'PR head tree recorded'; fi
adb shell getprop ro.build.fingerprint >>river-evidence/source.txt
cd river-evidence
test -z "$(adb shell pm path "$app")"
adb install ../app/build/outputs/apk/debug/app-debug.apk
adb install -t ../app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell wm dismiss-keyguard
# The slim ATD image omits both Settings and the stock launcher.
if [[ ${1:-} != displays ]]; then
  adb shell am start -W -a android.settings.SETTINGS
  adb shell am force-stop com.android.launcher3
fi
adb logcat -v threadtime -s AndroidRuntime:E WaterJourney:I Vulkan:E libc:F >guest.log &
logpid=$!
finish() {
  set +e
  kill "$logpid" 2>/dev/null
  timeout 10s adb exec-out screencap -p >end.png
  timeout 8s adb shell dumpsys SurfaceFlinger --list >layers.txt
  timeout 8s adb shell dumpsys window windows >focus.txt
  timeout 8s adb shell dumpsys activity exit-info "$app" >exit-info.txt
  timeout 12s adb exec-out run-as "$app" tar -cf - files > capture.tar
  if test -s capture.tar; then
    tar -xf capture.tar --wildcards 'files/*.png' 'files/*.json' 'files/*.tsv' 'files/switch-*.txt' 2>/dev/null
  fi
}
trap finish EXIT
size() { adb shell wm size "$1"; adb shell wm density "$2"; sleep 3; }
step() {
  local name=$1 scenario=$2 expected=$3
  shift 3
  timeout 10s adb shell am force-stop "$app"
  timeout 210s adb shell am instrument -w -r -e scenario "$scenario" "$@" "$app.test/$ns.GenesisSmoke" | tee "$name.log"
  grep -Fq "$expected" "$name.log"
  grep -Fq "INSTRUMENTATION_CODE: -1" "$name.log"
  if [[ $scenario == riverSlots ]]; then
    mkdir "$name-frames"
    adb exec-out run-as "$app" tar -cf - files | tar -xf - -C "$name-frames" --wildcards 'files/switch-*'
  fi
}
size 540x1200 210
step create riverCreate RIVER_CREATE_PASS
step compact riverSlots RIVER_SWITCH_PASS
size 1040x850 160
step wide riverSlots RIVER_SWITCH_PASS
if [[ ${1:-} == displays ]]; then
  size 541x1199 210
  step odd riverSlots RIVER_SWITCH_PASS
  exit 0
fi
for leg in grove quarry regent wheel shaft recover returnhome relight bore bed compact-bed; do
  if [[ $leg == compact-bed ]]; then size 540x1200 210; fi
  action=${leg#compact-}
  step "$leg" waterJourney WATER_JOURNEY_PASS -e from "$action" -e until "$action" -e column 8 -e seed 40101 -e tree 5 -e terrain 2 -e kit on -e bow on -e index on
  adb exec-out run-as "$app" cat files/journey/backend.json >"$leg.json"
  adb exec-out run-as "$app" cat files/vesperwake-world-slot-1.bin | sha256sum >"$leg.sha256"
done
step return riverSlots RIVER_SWITCH_PASS

# Keep a second settlement on the same seed. Compare the original before
# returning so a write to the wrong world cannot get hidden by reactivation.
step cabin-switch riverCabin RIVER_SWITCH_PASS
first=$(adb exec-out run-as "$app" cat files/vesperwake-world-slot-1.bin | sha256sum)
for leg in grove camp homecheck; do
  step "second-$leg" waterJourney WATER_JOURNEY_PASS -e from "$leg" -e until "$leg" -e slot 2 -e tree 5 -e seed 40101 -e terrain 2
  test "$first" = "$(adb exec-out run-as "$app" cat files/vesperwake-world-slot-1.bin | sha256sum)"
done
step back riverBack RIVER_SWITCH_PASS
size 1040x850 160
for leg in echo tongue; do
  step "$leg" waterJourney WATER_JOURNEY_PASS -e from "$leg" -e until "$leg" -e seed 40101 -e terrain 2 -e column -12
  adb exec-out run-as "$app" cat files/journey/backend.json >"$leg.json"
done
