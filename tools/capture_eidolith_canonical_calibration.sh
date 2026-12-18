#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && ${VESPER_DISPOSABLE_EMULATOR:-} == 1 && ${VESPER_EIDOLITH_CANONICAL_CALIBRATION:-} == 1 ]]
serial=${1:?one fresh disposable emulator serial required}
[[ $serial =~ ^emulator-[0-9]+$ ]]
[[ $(timeout 4s adb -s "$serial" shell getprop ro.kernel.qemu | tr -d '\r') == 1 ||
   $(timeout 4s adb -s "$serial" shell getprop ro.boot.qemu | tr -d '\r') == 1 ]]
sha256sum -c tools/eidolith-canonical-calibration-source.sha256
pkg=com.shamelessabyss.vesperwake.eidolithstratalab
runner=com.shamelessabyss.vesperwake.eidolith.EidolithCanonicalCalibration
out=evidence/canonical-edtp
mkdir "$out"
timeout 150s adb -s "$serial" shell am instrument -w -r -e eidolithCanonicalCalibration true "$pkg.test/$runner" |
  tee "$out/instrumentation.txt"
grep -Fxq 'INSTRUMENTATION_CODE: -1' "$out/instrumentation.txt"
[[ $(grep -c '^EIDOLITH_CANONICAL_CANVAS_CAPTURE_PASS:' "$out/instrumentation.txt") == 1 ]]
! grep -Eq 'EIDOLITH_CANONICAL_CANVAS_CAPTURE_FAIL|INSTRUMENTATION_FAILED' "$out/instrumentation.txt"
for name in complete.txt canonical-finished-srgb-bank.rgba compact.edtp compact.expected.rgba fold-size.edtp fold-size.expected.rgba; do
  timeout 15s adb -s "$serial" exec-out run-as "$pkg" cat "cache/canonical-edtp-v1/$name" > "$out/$name"
done
python3 tools/check_eidolith_canonical_calibration.py "$out" app/src/eidolithCanonicalCalibrationTest/assets/edtp
