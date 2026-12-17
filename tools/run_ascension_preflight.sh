#!/usr/bin/env bash
set -euo pipefail
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
mkdir -p evidence
if ! timeout 600s python3 tools/smoke_official_apk.py "$RUNNER_TEMP/test-only.apk" \
  --serial "$serial" --out evidence --source-commit "$GITHUB_SHA" --workflow-run "$GITHUB_RUN_ID" --awakening |
  tee evidence/preflight-smoke.log; then
  adb -s "$serial" logcat -d -t 8000 > evidence/preflight-logcat.txt || true
  exit 1
fi
grep -Fxq 'SIGNED_ANDROID_STAGE: SIGNED_ANDROID_SMOKE_PASS' evidence/preflight-smoke.log
