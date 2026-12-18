#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# One fresh hosted AVD: no pre-focus input, dialog dismissal, or retry boot.
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && ${VESPER_DISPOSABLE_EMULATOR:-} == 1 && $# == 0 ]] || exit 2
[[ -n ${RUNNER_TEMP:-} && -d "$RUNNER_TEMP" && -n ${ANDROID_HOME:-} ]] || exit 2
[[ -c /dev/kvm && -r /dev/kvm && -w /dev/kvm ]] || {
  echo 'EIDOLITH_EMULATOR_BOOT_INFRA: KVM unavailable' >&2; exit 2;
}
cd "$(dirname "$0")/.."
mkdir -p evidence
serial=emulator-5554
image='system-images;android-35;default;x86_64'
image_properties="$ANDROID_HOME/system-images/android-35/default/x86_64/source.properties"
adb="$ANDROID_HOME/platform-tools/adb"
emulator="$ANDROID_HOME/emulator/emulator"
export PATH="$ANDROID_HOME/platform-tools:$PATH"
export EIDOLITH_EMULATOR_HOME_READ_ONLY=1
export ANDROID_AVD_HOME
ANDROID_AVD_HOME=$(mktemp -d "$RUNNER_TEMP/eidolith-api35-no-input.XXXXXXXX")
emulator_pid=
cleanup() {
  local status=$?
  trap - EXIT
  if [[ -n $emulator_pid ]] && kill -0 "$emulator_pid" 2>/dev/null; then
    # Address only the fixed serial in this isolated runner and only if QEMU.
    if [[ $(timeout 4s "$adb" -s "$serial" shell getprop ro.kernel.qemu 2>/dev/null | tr -d '\r' || true) == 1 ||
          $(timeout 4s "$adb" -s "$serial" shell getprop ro.boot.qemu 2>/dev/null | tr -d '\r' || true) == 1 ]]; then
      timeout 6s "$adb" -s "$serial" emu kill >/dev/null 2>&1 || true
    fi
    kill "$emulator_pid" 2>/dev/null || true
    for _ in 1 2 3 4; do
      kill -0 "$emulator_pid" 2>/dev/null || break
      sleep .25
    done
    kill -KILL "$emulator_pid" 2>/dev/null || true
  fi
  if [[ -n $emulator_pid ]]; then wait "$emulator_pid" 2>/dev/null || true; fi
  rm -rf -- "$ANDROID_AVD_HOME"
  exit "$status"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

sdkmanager --install emulator "$image"
[[ -r "$image_properties" && -x "$adb" && -x "$emulator" ]] || {
  echo 'EIDOLITH_EMULATOR_BOOT_INFRA: SDK image or executables unavailable' >&2; exit 2;
}
devices=$(timeout 10s "$adb" devices)
if awk '$1 == "emulator-5554" {found=1} END{exit !found}' <<< "$devices"; then
  echo 'EIDOLITH_EMULATOR_BOOT_INFRA: preexisting emulator on reserved port' >&2; exit 2
fi
printf 'no\n' | avdmanager create avd --force --name eidolith-api35-no-input \
  --package "$image" --device pixel_7
boot=evidence/android-retirement-boot.txt
{
  printf 'sdk_image=%s\n' "$image"
  grep -E '^(Pkg.Revision|AndroidVersion.ApiLevel|SystemImage.Abi|SystemImage.TagId)=' "$image_properties" || true
  printf 'launch_utc=%s\n' "$(date -u +%FT%TZ)"
} > "$boot"
"$emulator" -port 5554 -avd eidolith-api35-no-input -no-window -gpu swiftshader_indirect \
  -noaudio -no-boot-anim -camera-back none -no-snapshot > evidence/android-retirement-emulator.txt 2>&1 &
emulator_pid=$!

deadline=$((SECONDS + 180))
while ((SECONDS < deadline)); do
  if ! kill -0 "$emulator_pid" 2>/dev/null; then
    echo 'EIDOLITH_EMULATOR_BOOT_INFRA: fresh emulator exited before boot completion' >&2; exit 1
  fi
  if [[ $(timeout 3s "$adb" -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true) == 1 ]]; then
    {
      printf 'boot_completed_utc=%s\n' "$(date -u +%FT%TZ)"
      printf 'build_fingerprint=%s\n' "$(timeout 3s "$adb" -s "$serial" shell getprop ro.build.fingerprint | tr -d '\r')"
    } >> "$boot"
    bash tools/smoke_eidolith_wsi_retirement_qa.sh
    exit 0
  fi
  sleep 1
done
echo 'EIDOLITH_EMULATOR_BOOT_INFRA: timed out before sys.boot_completed' >&2
exit 1
