#!/usr/bin/env bash
set -euo pipefail
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
mkdir -p evidence
renderer_args=()
if [[ ${VESPER_REQUIRE_VULKAN:-0} == 1 ]]; then renderer_args+=(--require-vulkan); fi
if ! timeout 600s python3 tools/smoke_official_apk.py "$RUNNER_TEMP/test-only.apk" \
  --serial "$serial" --out evidence --source-commit "$GITHUB_SHA" --workflow-run "$GITHUB_RUN_ID" --awakening "${renderer_args[@]}" |
  tee evidence/preflight-smoke.log; then
  adb -s "$serial" logcat -d -t 8000 > evidence/preflight-logcat.txt || true
  exit 1
fi
grep -Fxq 'SIGNED_ANDROID_STAGE: SIGNED_ANDROID_SMOKE_PASS' evidence/preflight-smoke.log

# This disposable fixture is signed only by the job's throwaway certificate.
adb -s "$serial" install -r "$RUNNER_TEMP/no-movie-test.apk" | grep -Fx Success
adb -s "$serial" shell pm clear com.shamelessabyss.vesperwake | grep -Fx Success
adb -s "$serial" logcat -c
adb -s "$serial" shell am start -W -a android.intent.action.MAIN \
  -c android.intent.category.LAUNCHER -n com.shamelessabyss.vesperwake/.AwakeningActivity
for i in $(seq 1 15); do
  adb -s "$serial" logcat -d -s VesperAwakening:I > evidence/missing-video-logcat.txt
  if grep -Fq 'fallback reason=open_asset_or_surface' evidence/missing-video-logcat.txt; then break; fi
  sleep 1
done
grep -Fq 'fallback reason=open_asset_or_surface' evidence/missing-video-logcat.txt
adb -s "$serial" shell uiautomator dump /data/local/tmp/vw-missing-video.xml
adb -s "$serial" exec-out cat /data/local/tmp/vw-missing-video.xml > evidence/missing-video-hierarchy.xml
grep -Fq 'com.shamelessabyss.vesperwake:id/awakening_enter' evidence/missing-video-hierarchy.xml
echo 'AWAKENING_MISSING_ASSET_FALLBACK_PASS' | tee evidence/missing-video-result.txt
