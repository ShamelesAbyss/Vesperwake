#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
# This cannot operate on an owner phone or a remote/attached non-QEMU device.
[[ ${RUNNER_ENVIRONMENT:-} == github-hosted && ${GITHUB_ACTIONS:-} == true &&
   ${VESPER_DISPOSABLE_EMULATOR:-} == 1 && ${GITHUB_EVENT_NAME:-} == push &&
   ${GITHUB_REPOSITORY:-} == ShamelesAbyss/Vesperwake &&
   ${GITHUB_REF:-} == refs/heads/engine/eidolith-field-game-parity-qa ]] || exit 2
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
[[ -d "$base" && ! -L "$base" && ! -e evidence/game-parity-result.json ]] || exit 2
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
for mode in canvas export; do
    if [[ $mode == export ]]; then
        device 12s shell pm clear --user 0 "$lab" | tr -d '\r' | grep -Fx Success
    fi
    instrument_status=0
    device 125s shell am instrument -w -r -e eidolithGameParity "$mode" "$lab.test/$runner" |
        tr -d '\r' > "$scratch/$mode.txt" || instrument_status=$?
    # Bounded lab-stage vocabulary only; do not publish raw instrumentation/stack trace.
    last=$(awk '/^INSTRUMENTATION_STATUS: stage=eidolith-game-parity-(export-preflight|canvas-control-preflight|opening-test-predecessor|opening-game|waiting-current-backend|focused-baseline|injecting-mine-touch|actual-drawn-moss-to-air|waiting-viewport-change|viewport-change-qualified|requesting-background-transition|waiting-resumed-backend|background-resume-qualified|closing-and-committing-save|synthetic-save-retained-mined-tile|opening-saved-game|waiting-reopened-backend|complete)$/ { last=$0 }
                END { print last=="" ? "not-observed" : substr(last, index(last, "eidolith-game-parity-")+length("eidolith-game-parity-")) }' "$scratch/$mode.txt")
    printf 'EIDOLITH_GAME_PARITY_STAGE: mode=%s last=%s host_exit=%s\n' "$mode" "$last" "$instrument_status"
    # Only exact bounded fields; no raw instrumentation text, stack, data, or traces.
    awk '/^INSTRUMENTATION_STATUS: resume=(unobserved|focus=[01] backend_draw=[01] raster=[01] stock=[01] tile=(missing_frame|outside_crop|not_air|air)) scope=[01] disabled=[01] life_budget=([0-9]|[1-3][0-9]|4[0-8]) last_native=(-[1-7]|[0-2]|9) last_close=(-[1-7]|[0-2]|9)$/ {
        if (++n==1) print "EIDOLITH_GAME_RESUME: " substr($0, length("INSTRUMENTATION_STATUS: resume=")+1)
    }' "$scratch/$mode.txt"
    if (( instrument_status!=0 )); then exit "$instrument_status"; fi

    # Fixed vocabulary only; consider any extra/wrong route marker a failure.
    device 10s logcat -d -v raw -s EidolithFieldNative:I | tr -d '\r' |
        awk 'n < 8 && /^EIDOLITH_FIELD_NATIVE_ROUTE:/ {
            if ($0 ~ /^EIDOLITH_FIELD_NATIVE_ROUTE: vulkan_owned_ahb_export (candidate_ready|first_queued|first_fence_completed)$/) print
            else print "EIDOLITH_FIELD_NATIVE_ROUTE: unrecognized"
            ++n
        }' > "$scratch/$mode.route"
done
python3 -I tools/eidolith_game_parity_result.py "$scratch/canvas.txt" "$scratch/export.txt" \
    "$scratch/canvas.route" "$scratch/export.route" "$base/$app" "$base/$verify" |
    tee evidence/game-parity-result.json
