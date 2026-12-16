#!/usr/bin/env bash
set -euo pipefail
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
export ANDROID_SERIAL="$serial"
mkdir -p evidence
if ! timeout 475s python3 tools/smoke_official_apk.py signed/Vesperwake-v0.0.1-android.apk --serial "$serial" --out evidence \
    --source-commit "$GITHUB_SHA" --workflow-run "$GITHUB_RUN_ID" |
     tee evidence/official-smoke.log || ! grep -Fq SIGNED_ANDROID_SMOKE_PASS evidence/official-smoke.log; then
  adb -s "$serial" logcat -d -t 1600 > evidence/official-smoke-logcat.txt || true
  exit 1
fi
(cd evidence; sha256sum signed-gameplay.png signed-restored-slot.png signed-runtime.json > SHA256SUMS.txt)
