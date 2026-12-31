#!/usr/bin/env bash
# GitHub-hosted emulator only. No device discovery, no signing credentials.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]
# The API 34 Pixel launcher can stall during package scans. Move it off
# the foreground before either APK is installed, as on the River AVDs.
# Never silence Android's error dialogs or interfere with a game process.
guest=(adb -s emulator-5554 shell)
[[ "$("${guest[@]}" getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
[[ "$("${guest[@]}" getprop ro.build.version.sdk | tr -d '\r')" == 34 ]]
home=$("${guest[@]}" cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tr -d '\r' | tail -n 1)
if [[ "$home" == com.google.android.apps.nexuslauncher/* ]]; then
    "${guest[@]}" am start -W -a android.settings.SETTINGS
    "${guest[@]}" am force-stop com.google.android.apps.nexuslauncher
fi
mkdir -p continuity
old=Vesperwake-v0.0.130-android.apk
args=("$old")
source_sha="$GITHUB_SHA"
if [[ "$GITHUB_EVENT_NAME" == workflow_dispatch ]]; then
    args=(signed/Vesperwake-v0.0.131-android.apk --previous "$old")
    source_sha="$(cat signed/SOURCE-COMMIT.txt)"
fi
# Bound diagnostics if the emulator disconnected. Keep the test exit status.
trap 'timeout -k 5s 15s adb -s emulator-5554 logcat -d -t 1200 > continuity/log.txt || true' EXIT
python3 tools/smoke_official_apk.py "${args[@]}" --verify-upgrade --out continuity --serial emulator-5554 --source-commit "$source_sha" --workflow-run "$GITHUB_RUN_ID"
