#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && ${VESPER_DISPOSABLE_EMULATOR:-} == 1 &&
   ${EIDOLITH_EMULATOR_HOME_READ_ONLY:-} == 1 ]] || exit 2
serial=emulator-5554
[[ $(timeout 4s adb -s "$serial" shell getprop ro.kernel.qemu | tr -d '\r') == 1 ||
   $(timeout 4s adb -s "$serial" shell getprop ro.boot.qemu | tr -d '\r') == 1 ]]
source tools/wait_eidolith_emulator_home.sh
mkdir -p evidence
trap 'timeout 8s adb -s "$serial" logcat -d -v threadtime -s ActivityTaskManager ActivityThread WindowManager ViewRootImpl > evidence/android-retirement-lifecycle.txt 2>&1 || true' EXIT
eidolith_wait_emulator_home "$serial" evidence/android-retirement-home-readiness
timeout 20s adb -s "$serial" install app/build/outputs/apk/debug/app-debug.apk | grep -Fx Success
timeout 20s adb -s "$serial" install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk | grep -Fx Success
timeout 45s adb -s "$serial" shell am instrument -w -r -e eidolithRetirementLab true \
  com.shamelessabyss.vesperwake.eidolithstratalab.test/com.shamelessabyss.vesperwake.eidolith.EidolithStrataFixtureSmoke \
  | tr -d '\r' | tee evidence/android-retirement-runtime.txt
e=evidence/android-retirement-runtime.txt
grep -Fxq 'INSTRUMENTATION_CODE: -1' "$e"
! grep -q 'EIDOLITH_WSI_RETIREMENT_LAB_FAIL:' "$e"
pass=$(grep -Fxc 'EIDOLITH_WSI_RETIREMENT_LAB_PASS: one visible texture; distinct render and present fences; exact retirement' "$e" || true)
unsupported=$(grep -Exc 'EIDOLITH_WSI_RETIREMENT_UNSUPPORTED: Unsupported: WSI present-fence (instance extensions|device feature)' "$e" || true)
if [[ $pass == 1 && $unsupported == 0 ]]; then
  echo 'PRESENT_FENCE_RUNTIME_PROVED (emulator, not physical)' | tee evidence/android-retirement-classification.txt
elif [[ $pass == 0 && $unsupported == 1 ]]; then
  echo 'CAPABILITY_OBSERVATION_ONLY (unsupported EXT tuple; no present taken)' | tee evidence/android-retirement-classification.txt
else
  echo 'Did not see an exclusive exact known result' >&2; exit 1
fi
