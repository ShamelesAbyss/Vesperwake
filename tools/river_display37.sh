#!/usr/bin/env bash
# AOSP ATD has a decimal system-image name. Run in its own hosted Linux VM.
set -euo pipefail
test "${GITHUB_ACTIONS:-}" = true
case "${1:-37}" in
  slim) image='system-images;android-37.0;aosp_atd;x86_64'; mode=displays ;;
  37) image='system-images;android-37.0;default;x86_64'; mode=full37 ;;
  *) exit 2 ;;
esac
# Retry only the hosted emulator archive read failure, before creating an AVD.
# Keep SDK Manager's package selection, signature checks and live diagnostics.
zip_warning='Warning: An error occurred while preparing SDK package Android Emulator: Error reading Zip content from a SeekableByteChannel.'
sdk_log=$(mktemp "${RUNNER_TEMP:?}/river-sdk.XXXXXXXX")
for attempt in 1 2 3; do
  if sdkmanager "emulator" "$image" </dev/null 2>&1 | tee "$sdk_log"; then
    break
  else
    status=("${PIPESTATUS[@]}")
  fi
  if (( status[1] != 0 )); then exit "${status[1]}"; fi
  # Progress uses carriage returns. A different or additional error is terminal.
  if (( status[0] != 1 || attempt == 3 )) ||
     [[ $(tr '\r' '\n' <"$sdk_log" | grep -E '^(Warning|Error):') != "$zip_warning" ]]; then
    exit "${status[0]}"
  fi
  echo "Retrying Android Emulator package download ($((attempt + 1))/3)" >&2
  sleep "$((5 * attempt))"
done
export ANDROID_AVD_HOME="${RUNNER_TEMP:?}/river-avd"
mkdir -p "$ANDROID_AVD_HOME"
echo no | avdmanager create avd -n river37 --path "$ANDROID_AVD_HOME/river37.avd" --package "$image" --device pixel_7
test -s "$ANDROID_AVD_HOME/river37.ini"
printf '\nhw.cpu.ncore=2\nhw.ramSize=3072\n' >>"$ANDROID_AVD_HOME/river37.avd/config.ini"
mkdir -p river-evidence
export ANDROID_SERIAL=emulator-5554
adb start-server
"$ANDROID_HOME/emulator/emulator" -avd river37 -port 5554 -no-window -gpu software -noaudio -no-boot-anim -camera-back none -no-snapshot >river-evidence/display37.log 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
for i in $(seq 1 120); do
  kill -0 "$pid"
  if timeout 5s adb get-state 2>/dev/null | grep -q device; then break; fi
  sleep 1
done
for i in $(seq 1 120); do
  kill -0 "$pid"
  if [[ "$(timeout 8s adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]; then break; fi
  sleep 2
done
test "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 37
for scale in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global "$scale" 0
done
bash tools/river_journey.sh "$mode"
