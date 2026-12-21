#!/usr/bin/env bash
# AOSP ATD has a decimal system-image name. Run in its own hosted Linux VM.
set -euo pipefail
test "${GITHUB_ACTIONS:-}" = true
image='system-images;android-37.0;aosp_atd;x86_64'
sdkmanager "emulator" "$image" </dev/null
echo no | avdmanager create avd -n river37 -k "$image" -d pixel_7
mkdir -p river-evidence
export ANDROID_SERIAL=emulator-5554
adb start-server
"$ANDROID_HOME/emulator/emulator" -avd river37 -port 5554 -no-window -gpu software -noaudio -no-boot-anim -camera-back none -no-snapshot >river-evidence/display37.log 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
timeout 240s adb wait-for-device
for i in $(seq 1 120); do
  kill -0 "$pid"
  if [[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]; then break; fi
  sleep 2
done
test "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 37
for scale in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global "$scale" 0
done
bash tools/river_journey.sh displays
