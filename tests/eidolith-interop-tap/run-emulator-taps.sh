#!/usr/bin/env bash
set -euo pipefail
: "${RUNNER_TEMP:?Hosted CI only}"
: "${ANDROID_HOME:?Android SDK missing}"
api="$1"; mode="$2"; port="$3"
case "$api:$mode:$port" in
  28:unsupported:5554|35:tap:5556) ;;
  *) echo 'Unrecognized disposable AVD combination' >&2; exit 1 ;;
esac
work="$RUNNER_TEMP/eidolith-emulator-ui"
test -d "$work/evidence"
sdk="$ANDROID_HOME"
serial="emulator-$port"
exec > >(tee "$work/evidence/api-$api.log") 2>&1
# Allow only the ephemeral hosted runner's KVM device.
test -c /dev/kvm
sudo chown "$(id -u):$(id -g)" /dev/kvm
export ANDROID_AVD_HOME="$work/avds-$api"
mkdir -p "$ANDROID_AVD_HOME"
printf 'no\n' | avdmanager create avd --force --name "eidolith-api-$api" \
  --package "system-images;android-$api;google_apis;x86_64"
device=("$sdk/platform-tools/adb" -s "$serial")
"${device[@]}" get-state >/dev/null 2>&1 && { echo 'AVD serial already occupied'; exit 1; }
"$sdk/emulator/emulator" -avd "eidolith-api-$api" -port "$port" -accel on -no-window -no-audio \
  -no-snapshot -no-boot-anim -gpu swiftshader_indirect > "$work/evidence/api-$api-boot.log" 2>&1 &
emu_pid=$!
cleanup() {
  "${device[@]}" logcat -d -t 400 > "$work/evidence/api-$api-logcat.txt" 2>/dev/null || true
  "${device[@]}" emu kill >/dev/null 2>&1 || true
  kill "$emu_pid" >/dev/null 2>&1 || true
  wait "$emu_pid" 2>/dev/null || true
}
trap cleanup EXIT
timeout 210 "${device[@]}" wait-for-device
for _ in {1..120}; do
  if [[ "$("${device[@]}" shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]; then break; fi
  kill -0 "$emu_pid"
  sleep 2
done
[[ "$("${device[@]}" shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]
"${device[@]}" shell wm dismiss-keyguard
"${device[@]}" install "$work/interop-debug.apk"
"${device[@]}" install "$work/interop-tap-test.apk"
# Explicit host shell evaluation only on this function's allowlisted, disposable emulator serial.
report='/sdcard/Download/EIDOLITH-diagnostics.json'
clean="$(timeout 10 "${device[@]}" shell 'test ! -e /sdcard/Download/EIDOLITH-diagnostics.json && printf absent')"
[[ "$clean" == absent ]] || { echo 'Destination is not clean; refusing stale-file readback'; exit 1; }
test_runner=com.shamelessabyss.vesperwake.preview.interop.taptest/com.shamelessabyss.vesperwake.eidolith.InteropTapSmoke
transcript="$work/evidence/api-$api-instrumentation.txt"
instrumentation_status=0
timeout 125 "${device[@]}" shell am instrument -w -e mode "$mode" "$test_runner" | tee "$transcript" ||
  instrumentation_status=$?
if (( instrumentation_status != 0 )) || ! grep -F "EIDOLITH_INTEROP_APP_TAPS_PASS $mode" "$transcript" ||
   ! grep -F 'EIDOLITH_INTEROP_AVD_PICKER_SAVE_PASS' "$transcript"; then
  # Corroborate failure without reading any content or silently qualifying the lane.
  if [[ "$api" == 28 ]]; then
    outcome="$(timeout 10 "${device[@]}" shell 'if test -s /sdcard/Download/EIDOLITH-diagnostics.json; then printf nonempty; elif test -e /sdcard/Download/EIDOLITH-diagnostics.json; then printf empty; else printf absent; fi' || true)"
    case "$outcome" in nonempty|empty|absent) ;; *) outcome=unavailable ;; esac
    echo "API 28 failure: instrumentation exit $instrumentation_status; exact Downloads path = $outcome"
  fi
  exit 1
fi
# Fail above 512 KiB without reading/printing an unbounded report; don't retain raw device data.
reported_size="$(timeout 10 "${device[@]}" shell 'wc -c < /sdcard/Download/EIDOLITH-diagnostics.json' | tr -d '[:space:]')"
[[ "$reported_size" =~ ^[0-9]{1,6}$ ]] && (( 10#$reported_size >= 1 && 10#$reported_size <= 524288 ))
timeout 10 "${device[@]}" exec-out head -c 524289 "$report" |
  python3 -I tests/eidolith-interop-tap/verify-avd-export.py "$mode" "$transcript" "$reported_size"
echo "EIDOLITH_INTEROP_TAP_SMOKE_PASS $mode"
