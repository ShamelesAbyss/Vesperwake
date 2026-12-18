#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# One fresh standard hosted emulator, no inputs or change to guest focus/settings.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${EIDOLITH_SAME_ROOT_DISPOSABLE:-}" == 1 && $# == 1 ]]
[[ -n "${RUNNER_TEMP:-}" && -d "$RUNNER_TEMP" && -n "${ANDROID_HOME:-}" && -c /dev/kvm && -r /dev/kvm && -w /dev/kvm ]]
apk=$1
[[ "$apk" == "$RUNNER_TEMP/eidolith-same-root-fixture.apk" ]]
test -f "$apk" && test -f "$RUNNER_TEMP/eidolith-same-root-fixture.sha256"
P=$(cd "$(dirname "$0")"; pwd)
export PATH="$ANDROID_HOME/platform-tools:$PATH"
adb="$ANDROID_HOME/platform-tools/adb"
emulator="$ANDROID_HOME/emulator/emulator"
test -x "$adb" && test -x "$emulator"
image='system-images;android-35;default;x86_64'
serial=emulator-5554
devices=$(timeout -k 2 5 "$adb" devices)
[[ $(tr -d '\r' <<< "$devices" | sed '/^[[:space:]]*$/d') == 'List of devices attached' ]]
export ANDROID_AVD_HOME
ANDROID_AVD_HOME=$(mktemp -d "$RUNNER_TEMP/eidolith-no-input.XXXXXXXX")
pid=
cleanup() {
  local status=$?
  trap - EXIT
  if [[ -n $pid ]] && kill -0 "$pid" 2>/dev/null; then
    kill "$pid" 2>/dev/null || true
    for _ in 1 2 3 4; do kill -0 "$pid" 2>/dev/null || break; sleep .25; done
    kill -KILL "$pid" 2>/dev/null || true
    wait "$pid" 2>/dev/null || true
  fi
  rm -rf -- "$ANDROID_AVD_HOME"
  exit "$status"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
printf 'no\n' | avdmanager create avd --name eidolith-same-root --package "$image" --device pixel_7 >/dev/null 2>&1
"$emulator" -port 5554 -avd eidolith-same-root -no-window -gpu swiftshader_indirect \
  -noaudio -no-boot-anim -camera-back none -no-snapshot >/dev/null 2>&1 &
pid=$!
deadline=$((SECONDS + 180))
while ((SECONDS < deadline)); do
  kill -0 "$pid" 2>/dev/null || { echo NONPASS_EMULATOR_EXITED; exit 1; }
  if state=$(timeout -k 1 3 "$adb" -s "$serial" shell getprop sys.boot_completed 2>/dev/null); then
    if [[ ${state//$'\r'/} == 1 ]]; then
      (cd "$RUNNER_TEMP"; sha256sum --strict --status -c eidolith-same-root-fixture.sha256) || {
        echo NONPASS_APK_SEAL; exit 1;
      }
      timeout -k 1 20 "$adb" -s "$serial" install "$apk" >/dev/null 2>&1 || { echo NONPASS_ISOLATED_INSTALL; exit 1; }
      python3 -B "$P/tools/run_exact_same_root.py"
      exit 0
    fi
  fi
  sleep 1
done
echo NONPASS_EMULATOR_BOOT_DEADLINE
exit 1
