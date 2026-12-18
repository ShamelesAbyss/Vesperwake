#!/usr/bin/env bash
set -euo pipefail
if [[ ${GITHUB_ACTIONS:-} != true || ${VESPER_DISPOSABLE_EMULATOR:-} != 1 ]]; then
  echo "EIDOLITH_DISPOSABLE_EMULATOR_REQUIRED: lab smoke refused before ADB setup" >&2
  exit 2
fi
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
[[ $(adb -s "$serial" shell getprop ro.kernel.qemu | tr -d '\r') == 1 || $(adb -s "$serial" shell getprop ro.boot.qemu | tr -d '\r') == 1 ]]
source tools/wait_eidolith_emulator_home.sh
mkdir -p evidence
on_exit() {
  local status=$?
  if ((status != 0)); then
    eidolith_emulator_focus_snapshot "$serial" evidence/android-strata-exit
  fi
  timeout 8s adb -s "$serial" logcat -d -v threadtime -s ActivityTaskManager ActivityThread WindowManager ViewRootImpl > evidence/android-strata-lifecycle.txt 2>&1 || true
  return "$status"
}
trap on_exit EXIT
if eidolith_wait_emulator_home "$serial" evidence/android-strata-home-readiness; then
  :
else
  readiness_status=$?
  case "$readiness_status" in
    1) echo "EIDOLITH_EMULATOR_HOME_NOT_READY: infrastructure blocked before lab instrumentation" >&2 ;;
    2) echo "EIDOLITH_EMULATOR_HOME_SETUP_REFUSED: emulator readiness setup failed before lab instrumentation" >&2 ;;
    *) echo "EIDOLITH_EMULATOR_HOME_CHECK_ERROR: unexpected status $readiness_status before lab instrumentation" >&2 ;;
  esac
  exit "$readiness_status"
fi
if [[ ${EIDOLITH_EMULATOR_HOME_READ_ONLY:-} == 1 ]]; then
  [[ ${GITHUB_ACTIONS:-} == true && ${VESPER_DISPOSABLE_EMULATOR:-} == 1 ]] || exit 2
  printf 'home_ready_utc=%s\n' "$(date -u +%FT%TZ)" >> evidence/android-strata-boot.txt
  # Restore the pinned action's animation settings only after genuine HOME
  # focus. These settings writes do not inject input or dismiss a dialog.
  for setting in window_animation_scale transition_animation_scale animator_duration_scale; do
    timeout 4s adb -s "$serial" shell settings put global "$setting" 0.0
  done
fi
adb -s "$serial" install app/build/outputs/apk/debug/app-debug.apk | grep -Fx Success
adb -s "$serial" install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk | grep -Fx Success
if [[ ${VESPER_EIDOLITH_FROZEN_LAYER:-} == 1 ]]; then
  [[ ${VESPER_EIDOLITH_CANONICAL_CALIBRATION:-} != 1 && ${VESPER_EIDOLITH_CANONICAL_INTERMEDIATE:-} != 1 ]]
  timeout 110s adb -s "$serial" shell am instrument -w -r -e eidolithFrozenLayerOrder true \
    com.shamelessabyss.vesperwake.eidolithstratalab.test/com.shamelessabyss.vesperwake.eidolith.EidolithFrozenLayerOrder |
    tee evidence/frozen-layer-order.txt
  grep -Fxq 'INSTRUMENTATION_CODE: -1' evidence/frozen-layer-order.txt
  [[ $(grep -Ec '^EIDOLITH_FROZEN_LAYER_ORDER_PASS: 2547984 exact A0/B/A1 bytes, actorOcclusion=[0-9]{2,4} and lamp/AIR/clip/epoch controls; software Canvas only sha=[0-9a-f]{64}$' evidence/frozen-layer-order.txt) == 1 ]]
  ! grep -Eq 'EIDOLITH_FROZEN_LAYER_ORDER_FAIL|INSTRUMENTATION_FAILED' evidence/frozen-layer-order.txt
  exit
fi
if [[ ${VESPER_EIDOLITH_CANONICAL_INTERMEDIATE:-} == 1 ]]; then
  [[ ${VESPER_EIDOLITH_CANONICAL_CALIBRATION:-} != 1 ]]
  timeout 120s adb -s "$serial" shell am instrument -w -r -e eidolithCanonicalIntermediate true \
    com.shamelessabyss.vesperwake.eidolithstratalab.test/com.shamelessabyss.vesperwake.eidolith.EidolithCanonicalIntermediate |
    tee evidence/origin-zero.txt
  grep -Fxq 'INSTRUMENTATION_CODE: -1' evidence/origin-zero.txt
  grep -Fxq 'EIDOLITH_ORIGIN_ZERO_CANVAS_PASS: no GPU, HWUI, AHB, production timing or direct presenter proof' evidence/origin-zero.txt
  grep -Fxq 'compact bytes=2442240 chunks=3 src=(0,0,192,192) sha=55b3026fbaf82350f01462848fe14d2cfe796d23a96c4b380c92088ec7b7561b' evidence/origin-zero.txt
  grep -Fxq 'fold-size bytes=17870208 chunks=18 src=(0,0,192,192) sha=eeb72d769b7550f54121f634f844bfdf5a1d7fa0b2b8c42d98d8b057d2468fe6' evidence/origin-zero.txt
  ! grep -Eq 'EIDOLITH_ORIGIN_ZERO_CANVAS_FAIL|INSTRUMENTATION_FAILED' evidence/origin-zero.txt
  exit
fi
if [[ ${VESPER_EIDOLITH_CANONICAL_CALIBRATION:-} == 1 ]]; then
  bash tools/capture_eidolith_canonical_calibration.sh "$serial"
  exit
fi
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
grep -Fxq 'EIDOLITH_ANDROID_FOSSIL_CANVAS_PASS' evidence/android-rust-strata.txt
grep -Fxq 'EIDOLITH_ANDROID_SKYLINE_CANVAS_PASS' evidence/android-rust-strata.txt

wide_expected='97d46fe01c21bdee7c5952d1b30eae97798f49aed50185201657bd262e7ab530,a21c4de1eae271020f7b3a56738d9412d5c22999930e98208752051b1a65d885'
grep -Fxq "EIDOLITH_ANDROID_WIDE_VIEWPORT_PASS: 2 draws; 137x73; all RGB pixels; $wide_expected" evidence/android-rust-strata.txt

live_expected='79c3826cf473ab70d75ccb4c4f249c297f541597fa666ddaedcefdc2f22dc5e0,3264d7417399d8cd50722c6d9753f4cbc8a186ad10817a5982b7f910a01a7924'
grep -Fxq "EIDOLITH_ANDROID_CANVAS_CAPTURE_REPLAY_PASS: 2 draws; 137x73; all RGB pixels; $live_expected" evidence/android-rust-strata.txt

# Keep the smoke result independent of the matched timing trace and pixel proof.
set +e
timeout 100s adb -s "$serial" shell am instrument -w -r -e eidolithNoReadback true \
  com.shamelessabyss.vesperwake.eidolithstratalab.test/com.shamelessabyss.vesperwake.eidolith.EidolithStrataFixtureSmoke |
  tee evidence/android-strata-no-readback.txt
no_readback_status=${PIPESTATUS[0]}
set -e
if ! grep -Fxq 'EIDOLITH_ANDROID_NO_READBACK_PASS: 5 requested buffers; 5 consumer observations; no FrameTimeline' evidence/android-strata-no-readback.txt ||
   ! grep -Fxq 'INSTRUMENTATION_CODE: -1' evidence/android-strata-no-readback.txt; then
  no_readback_status=1
  eidolith_emulator_focus_snapshot "$serial" evidence/android-strata-no-readback
fi

# Separate no-readback matched replay. Keep comparison evidence out of pixel-proof output.
set +e
timeout 150s adb -s "$serial" shell am instrument -w -r -e eidolithPacing true \
  com.shamelessabyss.vesperwake.eidolithstratalab.test/com.shamelessabyss.vesperwake.eidolith.EidolithStrataFixtureSmoke |
  tee evidence/android-strata-pacing-log.txt
pacing_status=${PIPESTATUS[0]}
set -e
# Preserve incomplete evidence even when instrumentation fails to qualify it.
trace_part=evidence/eidolith-matched-pacing.json.partial
if timeout --kill-after=2s 8s adb -s "$serial" shell run-as com.shamelessabyss.vesperwake.eidolithstratalab cat files/eidolith-matched-pacing.json \
    > "$trace_part" 2> evidence/android-strata-pacing-export-error.txt && [[ -s "$trace_part" ]]; then
  mv "$trace_part" evidence/eidolith-matched-pacing.json
else
  rm -f "$trace_part"
fi
if [[ "$pacing_status" != 0 ]] || ! grep -Fxq 'INSTRUMENTATION_CODE: -1' evidence/android-strata-pacing-log.txt \
    || [[ ! -s evidence/eidolith-matched-pacing.json ]]; then
  eidolith_emulator_focus_snapshot "$serial" evidence/android-strata-pacing
  timeout --kill-after=2s 8s adb -s "$serial" logcat -b crash -d -v threadtime \
    > evidence/android-strata-pacing-crash.txt 2>&1 || true
  timeout --kill-after=2s 8s adb -s "$serial" shell dumpsys activity exit-info \
    com.shamelessabyss.vesperwake.eidolithstratalab > evidence/android-strata-pacing-exit-info.txt 2>&1 || true
  echo 'Matched pacing did not qualify; preserved available trace and instrumentation evidence.' >&2
  exit 1
fi
apk_hash=$(sha256sum app/build/outputs/apk/debug/app-debug.apk | cut -d ' ' -f1)
node -e 'const fs=require("node:fs"); const t=JSON.parse(fs.readFileSync(process.argv[1],"utf8"));
  if(!Array.isArray(t.runs)||t.runs.length!==4||!t.runs.every(r=>r.context.build_sha256===process.argv[2])) process.exit(1)' \
  evidence/eidolith-matched-pacing.json "$apk_hash"
node tools/eidolith_pacing_compare.mjs evidence/eidolith-matched-pacing.json > evidence/eidolith-pacing-summary.json

# A matching timing trace does not excuse a failed independent no-readback smoke.
[[ "$no_readback_status" == 0 ]]
