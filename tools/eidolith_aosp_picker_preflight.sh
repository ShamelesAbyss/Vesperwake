#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
umask 077
[[ ${GITHUB_ACTIONS:-} == true && ${RUNNER_OS:-} == Linux && ${RUNNER_ENVIRONMENT:-} == github-hosted ]] || exit 1
: "${ANDROID_HOME:?}" "${RUNNER_TEMP:?}"
orig=$ANDROID_HOME
emu=$orig/emulator/emulator
adb=$orig/platform-tools/adb
sdkmgr=$orig/cmdline-tools/latest/bin/sdkmanager
avdmgr=$orig/cmdline-tools/latest/bin/avdmanager
[[ -c /dev/kvm && -r /dev/kvm && -w /dev/kvm ]] || { echo existing_kvm_unavailable; exit 1; }
for file in "$emu" "$adb" "$sdkmgr" "$avdmgr"; do
    [[ -x $file ]] || { echo preinstalled_sdk_tool_missing; exit 1; }
done
timeout 12 "$emu" -accel-check | grep -Eqi '^KVM .*installed and usable' || { echo existing_kvm_unusable; exit 1; }

scratch=$(mktemp -d "$RUNNER_TEMP/eid-picker.XXXXXX")
guest= bridge=
cleanup() {
    for pid in "$guest" "$bridge"; do
        if [[ -n $pid ]]; then kill -TERM "$pid" 2>/dev/null || :; fi
    done
    for pass in 1 2 3; do
        if ! { [[ -n $guest ]] && kill -0 "$guest" 2>/dev/null; } &&
           ! { [[ -n $bridge ]] && kill -0 "$bridge" 2>/dev/null; }; then break; fi
        sleep 1
    done
    for pid in "$guest" "$bridge"; do
        if [[ -n $pid ]]; then kill -KILL "$pid" 2>/dev/null || :; wait "$pid" 2>/dev/null || :; fi
    done
    rm -rf -- "$scratch"
}
trap cleanup EXIT
sdk=$scratch/sdk
image='system-images;android-35;default;x86_64'
relative=system-images/android-35/default/x86_64
agreements=$orig/licenses/android-sdk-license
[[ -s $agreements ]] || { echo existing_sdk_agreement_missing; exit 1; }
mkdir -p "$sdk/licenses" "$scratch/avd" "$scratch/user" "$scratch/home"
cp -- "$agreements" "$sdk/licenses/android-sdk-license"
unset ADB_SERVER_SOCKET ANDROID_SERIAL ANDROID_ADB_SERVER_ADDRESS
export HOME=$scratch/home ANDROID_USER_HOME=$scratch/user ANDROID_AVD_HOME=$scratch/avd
export ANDROID_HOME=$sdk ANDROID_SDK_ROOT=$sdk ANDROID_ADB_SERVER_PORT=15037
if [[ -s $orig/$relative/package.xml ]]; then
    mkdir -p "$sdk/system-images/android-35/default"
    ln -s "$orig/$relative" "$sdk/$relative"
else
    timeout --kill-after=5s 135s "$sdkmgr" --sdk_root="$sdk" --install "$image" </dev/null \
        >"$scratch/provision.log" 2>&1 || { echo scratch_image_provisioning_unavailable; exit 1; }
fi
cmp -s -- "$agreements" "$sdk/licenses/android-sdk-license" || { echo sdk_agreement_changed; exit 1; }
test -s "$sdk/$relative/package.xml"
name=eidpicker${GITHUB_RUN_ID:?}${RANDOM}
serial=emulator-5580
listeners=$(ss -ltnH '( sport = :15037 or sport = :5580 or sport = :5581 )')
[[ -z $listeners ]] || { echo loopback_ports_in_use; exit 1; }
printf 'no\n' | timeout --kill-after=2s 40s "$avdmgr" create avd -n "$name" --path "$scratch/avd/$name.avd" \
    --package "$image" --device pixel_7 >"$scratch/avd.log" 2>&1 || { echo avd_creation_failed; exit 1; }
"$adb" -L tcp:127.0.0.1:15037 server nodaemon >"$scratch/adb.log" 2>&1 &
bridge=$!
"$emu" -avd "$name" -port 5580 -accel on -gpu swiftshader_indirect -no-window -no-snapshot \
    -no-audio -no-boot-anim -no-metrics -camera-front none -camera-back none >"$scratch/emu.log" 2>&1 &
guest=$!
ctl() { timeout --kill-after=2s 6s "$adb" -H 127.0.0.1 -P 15037 "$@"; }
dev() { ctl -s "$serial" "$@"; }
prop() { dev shell getprop "$1" | tr -d '\r'; }
end=$((SECONDS+175))
ready=false
while (( SECONDS < end )); do
    kill -0 "$guest" 2>/dev/null || { echo emulator_exited_before_boot; exit 1; }
    kill -0 "$bridge" 2>/dev/null || { echo private_adb_exited; exit 1; }
    rows=$(ctl devices 2>/dev/null | awk 'NR>1 && NF>=2 {print $1,$2}' || :)
    [[ -z $rows || $rows == "$serial offline" || $rows == "$serial device" ]] || { echo ambiguous_loopback_adb; exit 1; }
    if [[ $rows == "$serial device" && $(prop sys.boot_completed 2>/dev/null || :) == 1 ]] &&
       dev shell cmd package path android >/dev/null; then
        ready=true
        break
    fi
    sleep 2
done
[[ $ready == true ]] || { echo emulator_boot_deadline; exit 1; }
[[ $(prop ro.boot.qemu.avd_name) == "$name" && $(prop ro.product.cpu.abi) == x86_64 && $(prop ro.build.version.sdk) == 35 ]]
[[ $(prop ro.kernel.qemu) == 1 || $(prop ro.boot.qemu) == 1 ]]
component=$(dev shell cmd package resolve-activity --brief --user 0 -a android.intent.action.CREATE_DOCUMENT \
    -c android.intent.category.OPENABLE -t application/json | tr -d '\r' | tail -1)
[[ $component == com.android.documentsui/* ]] || { echo stock_picker_not_resolved; exit 1; }
dev shell dumpsys package com.android.providers.downloads > "$scratch/providers.txt"
grep -Fq 'com.android.providers.downloads.documents' "$scratch/providers.txt" || { echo stock_downloads_provider_not_resolved; exit 1; }
printf '%s\n' 'booted=1 fresh_avd=1 api=35 abi=x86_64 graphics=swiftshader_requested stock_picker_resolved=1 downloads_provider_resolved=1 apk_installed=0 actual_picker_open=0'
