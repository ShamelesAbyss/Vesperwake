#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
[[ ${RUNNER_ENVIRONMENT:-} == github-hosted && ${GITHUB_ACTIONS:-} == true &&
   ${VESPER_DISPOSABLE_EMULATOR:-} == 1 && ${GITHUB_EVENT_NAME:-} == push &&
   ${GITHUB_REPOSITORY:-} == ShamelesAbyss/Vesperwake &&
   ${GITHUB_REF:-} == refs/heads/engine/eidolith-field-window-export-qa ]] || exit 2
source tools/smoke_emulator_target.sh
adb() { command timeout --kill-after=2s 8s adb "$@"; }
pin_disposable_emulator
unset -f adb
lab=com.shamelessabyss.vesperwake.preview.eidolith
runner=com.shamelessabyss.vesperwake.eidolith.EidolithStrataFixtureSmoke
dir=evidence/field-apks
proof=evidence/field-window-proof.txt
app=Vesperwake-Eidol-Field-x86_64-debug.apk
tests=Vesperwake-Eidol-Field-x86_64-test.apk
[[ ! -e "$proof" && -d "$dir" && ! -L "$dir" ]] || exit 2
packages=$(timeout --kill-after=2s 12s adb -s "$ANDROID_SERIAL" shell pm list packages -u --user 0 | tr -d '\r')
if grep -Fxq "package:$lab" <<<"$packages" || grep -Fxq "package:$lab.test" <<<"$packages"; then
    echo 'Existing Field preview package refused; no installs performed' >&2
    exit 2
fi
for file in SHA256SUMS.txt "$app" "$tests"; do [[ -f "$dir/$file" && ! -L "$dir/$file" ]] || exit 2; done
mapfile -t hashes < "$dir/SHA256SUMS.txt"
[[ ${#hashes[@]} == 2 && "${hashes[0]}" =~ ^[a-f0-9]{64}"  $app"$ &&
   "${hashes[1]}" =~ ^[a-f0-9]{64}"  $tests"$ ]] || exit 2
(cd "$dir"; sha256sum --strict -c SHA256SUMS.txt)
timeout --kill-after=5s 60s adb -s "$ANDROID_SERIAL" install "$dir/$app" | grep -Fx Success
timeout --kill-after=5s 60s adb -s "$ANDROID_SERIAL" install -t "$dir/$tests" | grep -Fx Success
tmp=$(mktemp)
trap 'rm -f -- "$tmp"' EXIT
set +e
timeout --kill-after=5s 135s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e eidolithFieldNativeTerrain true \
    -e eidolithFieldWindowExport true -e eidolithFieldWindowExportApkSha256 "${hashes[0]%% *}" \
    "$lab.test/$runner" | tr -d '\r' > "$tmp"
statuses=("${PIPESTATUS[@]}")
set -e
if [[ ${statuses[0]} != 0 || ${statuses[1]} != 0 ||
      $(grep -Ec '^INSTRUMENTATION_CODE:' "$tmp" || true) != 1 ]] ||
   ! grep -Fxq 'INSTRUMENTATION_CODE: -1' "$tmp"; then
    diagnostic='^EIDOLITH_FIELD_WINDOW_DIAGNOSTIC: (SELECTOR|DEVICE_BUILD|INSTALLED_HASH|FIXTURE_SAVE|ATLAS_REFERENCE|FIXTURE_LAUNCH|FIELD_VIEW|SCENE_LEASE|BEFORE_CANVAS_PIXELCOPY|EXPORT_PIXELCOPY|AFTER_CANVAS_PIXELCOPY|SAME_SUBJECT|CANVAS_BOOKENDS|EXPORT_ARGB_MISMATCH|AIR_SOLID_REFERENCE|VISIBLE_NATIVE_GATE|WARM_FALLBACK_GATE)$'
    phase=UNCLASSIFIED_PROTOCOL
    if [[ $(grep -Ec "$diagnostic" "$tmp" || true) == 1 ]]; then
        phase=$(grep -Ex "$diagnostic" "$tmp" | cut -d' ' -f2)
    fi
    printf 'scope=disposable-QEMU\nstatus=FAILED\ninstrument_exit=%s\nphase=%s\n' "${statuses[0]}" "$phase" | tee "$proof"
    exit 1
fi
marker='^EIDOLITH_FIELD_OFFSCREEN_EXPORT_WINDOW_PARITY_PASS pixels=[1-9][0-9]* scope=single-live-chunk-hosted-not-panel$'
if [[ $(grep -Ec "$marker" "$tmp" || true) != 1 ]]; then
    printf 'scope=disposable-QEMU\nstatus=FAILED\nreason=no_unique_exact_window_parity\n' | tee "$proof"
    exit 1
fi
printf 'scope=disposable-QEMU\nstatus=PASS\napp_sha256=%s\ntest_sha256=%s\n' "${hashes[0]%% *}" "${hashes[1]%% *}" > "$proof"
grep -Ex "$marker" "$tmp" | tee -a "$proof"
