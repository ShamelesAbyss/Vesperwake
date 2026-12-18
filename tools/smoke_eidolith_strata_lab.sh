#!/usr/bin/env bash
set -euo pipefail
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
[[ $(adb -s "$serial" shell getprop ro.kernel.qemu | tr -d '\r') == 1 || $(adb -s "$serial" shell getprop ro.boot.qemu | tr -d '\r') == 1 ]]
adb -s "$serial" install app/build/outputs/apk/debug/app-debug.apk | grep -Fx Success
adb -s "$serial" install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk | grep -Fx Success
timeout 180s adb -s "$serial" shell am instrument -w -r \
  com.shamelessabyss.vesperwake.eidolithstratalab.test/com.shamelessabyss.vesperwake.eidolith.EidolithStrataFixtureSmoke |
  tee evidence/android-rust-strata.txt
grep -Fq EIDOLITH_ANDROID_RUST_STRATA_TEXTURE_PASS evidence/android-rust-strata.txt
grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/android-rust-strata.txt

# Compare Android-reported full readback hashes to the separately compiled C++ oracle.
hidden=$("$RUNNER_TEMP/strata-cpu" 00010203050404030102000503000302 | sha256sum | cut -d ' ' -f1)
revealed=$("$RUNNER_TEMP/strata-cpu" 00010203050404040102000503000302 | sha256sum | cut -d ' ' -f1)
[[ "$hidden" != "$revealed" ]]
grep -Fq "$hidden" evidence/android-rust-strata.txt
grep -Fq "$revealed" evidence/android-rust-strata.txt
printf '%s\n%s\n' "$hidden" "$revealed" > evidence/independent-strata-oracle-sha256.txt

# Cross-check the complete ordered traverse, including a return to the initial crop.
grids=(
  00010203050404040102000503000302
  01020300040404000200050000030200
  00000000010203000404040002000500
  00000000000102030504040401020005
  00010203050404040102000503000302
)
for grid in "${grids[@]}"; do
  "$RUNNER_TEMP/strata-cpu" "$grid" | sha256sum | cut -d ' ' -f1
done > evidence/independent-strata-traverse-sha256.txt
traverse=$(paste -sd, evidence/independent-strata-traverse-sha256.txt)
grep -Fxq "EIDOLITH_ANDROID_RUST_STRATA_TRAVERSE: $traverse" evidence/android-rust-strata.txt
grep -Eq '^EIDOLITH_ANDROID_RUST_STRATA_VERIFICATION_TRANSACTION_NS: [1-9][0-9]*(,[1-9][0-9]*){5}$' evidence/android-rust-strata.txt
grep -Fxq 'EIDOLITH_ANDROID_PERSISTENT_SESSION_PASS: 1 open; 5 frames; duplicate open and post-close submit rejected' evidence/android-rust-strata.txt
grep -Fxq 'EIDOLITH_ANDROID_STRATA_RETIREMENT_PASS: detached held texture; retired once; reopened fresh texture' evidence/android-rust-strata.txt
bash tools/check_eidolith_seeded_android_log.sh "$RUNNER_TEMP/strata-cpu" evidence/android-rust-strata.txt
grep -Fxq 'EIDOLITH_ANDROID_NO_READBACK_PASS: 5 requested buffers; 5 consumer observations; no FrameTimeline' evidence/android-rust-strata.txt
grep -Fxq 'EIDOLITH_ANDROID_FOSSIL_CANVAS_PASS' evidence/android-rust-strata.txt
