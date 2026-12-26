#!/usr/bin/env bash
# GitHub-hosted emulator only. No device discovery, no signing credentials.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]
mkdir -p continuity
old=Vesperwake-v0.0.10-android.apk
args=("$old")
source_sha="$GITHUB_SHA"
if [[ "$GITHUB_EVENT_NAME" == workflow_dispatch ]]; then
    args=(signed/Vesperwake-v0.0.11-android.apk --previous "$old")
    source_sha="$(cat signed/SOURCE-COMMIT.txt)"
fi
trap 'adb -s emulator-5554 logcat -d -t 1200 > continuity/log.txt || true' EXIT
python3 tools/smoke_official_apk.py "${args[@]}" --verify-upgrade --out continuity --serial emulator-5554 --source-commit "$source_sha" --workflow-run "$GITHUB_RUN_ID"
