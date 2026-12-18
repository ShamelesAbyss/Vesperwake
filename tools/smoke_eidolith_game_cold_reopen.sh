#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
# This cannot operate on an owner phone or a remote/attached non-QEMU device.
[[ ${RUNNER_ENVIRONMENT:-} == github-hosted && ${GITHUB_ACTIONS:-} == true &&
   ${VESPER_DISPOSABLE_EMULATOR:-} == 1 && ${GITHUB_EVENT_NAME:-} == push &&
   ${GITHUB_REPOSITORY:-} == ShamelesAbyss/Vesperwake &&
   ${GITHUB_REF:-} == refs/heads/engine/eidolith-field-cold-reopen-qa ]] || exit 2
source tools/smoke_emulator_target.sh
adb() { command timeout --kill-after=2s 8s adb "$@"; }
pin_disposable_emulator
unset -f adb
device() { local limit=$1; shift; timeout --kill-after=4s "$limit" adb -s "$ANDROID_SERIAL" "$@"; }
lab=com.shamelessabyss.vesperwake.preview.eidolith
runner=com.shamelessabyss.vesperwake.eidolith.EidolithStrataFixtureSmoke
base=evidence/field-apks
app=Vesperwake-Eidol-Field-x86_64-debug.apk
verify=Vesperwake-Eidol-Field-x86_64-test.apk
[[ -d "$base" && ! -L "$base" && ! -e evidence/game-cold-reopen.json ]] || exit 2
for file in "$app" "$verify" SHA256SUMS.txt; do [[ -f "$base/$file" && ! -L "$base/$file" ]] || exit 2; done
mapfile -t hashes < "$base/SHA256SUMS.txt"
[[ ${#hashes[@]} == 2 && "${hashes[0]}" =~ ^[a-f0-9]{64}"  $app"$ &&
   "${hashes[1]}" =~ ^[a-f0-9]{64}"  $verify"$ ]] || exit 2
(cd "$base"; sha256sum --strict -c SHA256SUMS.txt)
packages=$(device 12s shell pm list packages -u --user 0 | tr -d '\r')
for pkg in "$lab" "$lab.test"; do
    if grep -Fxq "package:$pkg" <<<"$packages"; then
        echo 'Existing Field package: refusing to overwrite or clear it' >&2
        exit 2
    fi
done
device 60s install "$base/$app" | grep -Fx Success
device 60s install -t "$base/$verify" | grep -Fx Success
scratch=$(mktemp -d)
device 125s shell am instrument -w -r -e eidolithGameColdPhase prepare "$lab.test/$runner" |
    tr -d '\r' > "$scratch/prepare"
args=$(python3 -I tools/eidolith_cold_reopen_result.py "$scratch/prepare" --part args)
prior=$(python3 -I tools/eidolith_cold_reopen_result.py "$scratch/prepare" --part pid)
[[ "$args" =~ ^[0-9,:a-f]{1,128}$ && "$prior" =~ ^[0-9]{1,7}$ ]] || exit 2
device 12s shell am force-stop --user 0 "$lab"
# Require explicit process absence; an ADB/transport error changes the status
# or stderr and cannot be mistaken for successful absence.
pidof_status=0
device 8s shell pidof "$lab" > "$scratch/after-stop.out" 2> "$scratch/after-stop.err" || pidof_status=$?
[[ $pidof_status == 1 && ! -s "$scratch/after-stop.out" && ! -s "$scratch/after-stop.err" ]] || exit 1
device 100s shell am instrument -w -r -e eidolithGameColdPhase reopen     -e eidolithGameColdSnapshot "$args" "$lab.test/$runner" | tr -d '\r' > "$scratch/reopen"
current=$(sed -nE 's/^EIDOLITH_COLD_REOPEN_PASS: prior=[0-9]{1,7} current=([0-9]{1,7}) sha=[a-f0-9]{64} first_focused=exact fresh_native=drawn$/\1/p' "$scratch/reopen")
[[ "$current" =~ ^[0-9]{1,7}$ && "$current" != "$prior" ]] || exit 1
# Limit Vulkan proof to the independently new PID; never emit raw logcat.
device 10s logcat -d -v raw "--pid=$current" -s EidolithFieldNative:I | tr -d '\r' |
    awk 'n < 8 && /^EIDOLITH_FIELD_NATIVE_ROUTE:/ {
        if ($0 ~ /^EIDOLITH_FIELD_NATIVE_ROUTE: vulkan_owned_ahb_export (candidate_ready|first_queued|first_fence_completed)$/) print
        else print "EIDOLITH_FIELD_NATIVE_ROUTE: unrecognized"
        ++n
    }' > "$scratch/route"
python3 -I tools/eidolith_cold_reopen_result.py "$scratch/prepare" --reopen "$scratch/reopen" --route "$scratch/route" |
    tee evidence/game-cold-reopen.json
