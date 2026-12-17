#!/usr/bin/env bash
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${VESPER_DISPOSABLE_EMULATOR:-}" == 1 ]] || { echo 'Hosted disposable test runner required' >&2; exit 1; }
: "${ANDROID_HOME:?Existing hosted Android SDK required}"
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
export PULSE_SINK=vesperwake
# Never run sdkmanager --licenses or pipe approval into SDK tools. Missing or
# newly required agreements fail with closed stdin rather than accepting terms.
[[ -f "$ANDROID_HOME/licenses/android-sdk-license" ]] || { echo 'Existing accepted hosted SDK terms required; no agreement will be accepted' >&2; exit 1; }
timeout 300s sdkmanager --install 'system-images;android-35;default;x86_64' </dev/null
name="prisma-${VESPER_TEST_GEOMETRY:-compact}-${GITHUB_RUN_ID:-test}"
export ANDROID_AVD_HOME="${RUNNER_TEMP:?Hosted runner temporary directory required}/prisma-avd"
mkdir -p "$ANDROID_AVD_HOME"
avd_path="$ANDROID_AVD_HOME/$name.avd"
printf 'no\n' | avdmanager create avd -n "$name" --path "$avd_path" --package 'system-images;android-35;default;x86_64' --device pixel_7
printf '\nhw.cpu.ncore=2\nhw.ramSize=2560\n' >> "$avd_path/config.ini"
mkdir -p evidence
adb start-server
# Explicitly share the server that pactl/ffmpeg use. The preceding capture was
# silent and the emulator reported a failed PA context; this is a routing attempt,
# not proof of audible playback. Never expose a TCP listener or relax PA auth.
pactl info > evidence/host-audio-info.txt
export PULSE_SERVER="${PULSE_SERVER:-$(LC_ALL=C pactl info | sed -n 's/^Server String: //p')}"
[[ -n "$PULSE_SERVER" ]] || { echo 'No existing host PulseAudio server found' >&2; exit 1; }
export PULSE_SINK=vesperwake
emulator -help-audio > evidence/emulator-audio-help.txt 2>&1 || true
emulator -avd "$name" -port 5554 -audio pa -no-window -gpu swiftshader_indirect -no-boot-anim -camera-back none -no-snapshot-save -no-metrics > evidence/emulator.log 2>&1 &
emulator_pid=$!
cleanup() {
  timeout --kill-after=2s 10s adb -s emulator-5554 emu kill >/dev/null 2>&1 || true
  if kill -0 "$emulator_pid" 2>/dev/null; then
    kill -TERM "$emulator_pid" 2>/dev/null || true
    for attempt in $(seq 1 10); do
      kill -0 "$emulator_pid" 2>/dev/null || break
      sleep 1
    done
    kill -KILL "$emulator_pid" 2>/dev/null || true
  fi
  wait "$emulator_pid" || true
}
trap cleanup EXIT
export ANDROID_SERIAL=emulator-5554
for attempt in $(seq 1 90); do
  if [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then break; fi
  kill -0 "$emulator_pid" || { tail -70 evidence/emulator.log; exit 1; }
  (( attempt % 6 != 0 )) || echo "Waiting for disposable Android boot ($attempt/90)"
  sleep 3
done
[[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]] || { echo 'Emulator boot timed out' >&2; exit 1; }
for setting in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global "$setting" 0; done
adb shell getprop ro.build.fingerprint > evidence/device-fingerprint.txt
adb shell getprop ro.product.model > evidence/device-model.txt
pactl list short sinks > evidence/host-audio-sinks.txt || true
pactl list short sink-inputs > evidence/host-audio-inputs.txt || true
bash tools/smoke_prisma.sh
