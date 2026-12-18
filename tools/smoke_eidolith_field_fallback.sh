#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && ${VESPER_DISPOSABLE_EMULATOR:-} == 1 ]] || exit 2
source tools/smoke_emulator_target.sh
adb() { command timeout --kill-after=2s 8s adb "$@"; }
pin_disposable_emulator
unset -f adb
lab=com.shamelessabyss.vesperwake.preview.eidolith
runner=com.shamelessabyss.vesperwake.eidolith.EidolithStrataFixtureSmoke
dir=evidence/field-apks
proof=evidence/field-fallback-runtime-result.txt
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
restore() {
    rm -f -- "$tmp"
    timeout --kill-after=2s 8s adb -s "$ANDROID_SERIAL" shell wm size reset >/dev/null 2>&1 || true
    timeout --kill-after=2s 8s adb -s "$ANDROID_SERIAL" shell wm density reset >/dev/null 2>&1 || true
}
trap restore EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
timeout --kill-after=2s 8s adb -s "$ANDROID_SERIAL" shell wm size 540x1200
timeout --kill-after=2s 8s adb -s "$ANDROID_SERIAL" shell wm density 210
set +e
timeout --kill-after=5s 180s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e eidolithFieldFallback true \
    "$lab.test/$runner" | tr -d '\r' > "$tmp"
statuses=("${PIPESTATUS[@]}")
set -e
# Preserve bounded, fixed-vocabulary lab-only Vulkan evidence without changing gates.
diagnostic=evidence/field-fallback-native-diagnostic.txt
timeout --kill-after=2s 8s adb -s "$ANDROID_SERIAL" logcat -d -v raw -s VesperEidField:I |
    tr -d '\r' |
    awk 'n < 12 && /^EIDOLITH_FIELD_NATIVE: phase=(open|submit|poll) status=(1|-[1-6]) reason=[a-z0-9_]+ atlas=[a-z0-9_]+$/ && length($0) <= 160 {print; ++n}' > "$diagnostic" || true
cat "$diagnostic"
grep -E '^INSTRUMENTATION_(STATUS|STATUS_CODE|CODE):|^EIDOLITH_' "$tmp" | head -45 || true
if [[ ${statuses[0]} != 0 || ${statuses[1]} != 0 ||
      $(grep -Ec '^INSTRUMENTATION_CODE:' "$tmp" || true) != 1 ]] ||
   ! grep -Fxq 'INSTRUMENTATION_CODE: -1' "$tmp"; then
    printf 'scope=disposable-QEMU\nstatus=FAILED\ninstrument_exit=%s\n' "${statuses[0]}" | tee "$proof"
    exit 1
fi
marker='^EIDOLITH_LIVE_FIELD_CANVAS_FALLBACK_PASS: seed=8; nativeDraws=0; warmBefore=[1-9][0-9]*; minedMoss=[1-9][0-9]*; warmReopened=[1-9][0-9]*$'
mapfile -t observations < "$diagnostic"
if [[ $(grep -Ec "$marker" "$tmp" || true) != 1 ||
      $(grep -Fc 'EIDOLITH_LIVE_NATIVE_FIELD_TERRAIN_PASS' "$tmp" || true) != 0 ||
      ${#observations[@]} != 2 ||
      ${observations[0]:-} != 'EIDOLITH_FIELD_NATIVE: phase=open status=1 reason=device_ready atlas=none' ||
      ${observations[1]:-} != 'EIDOLITH_FIELD_NATIVE: phase=submit status=-1 reason=hardware_buffer_import_size atlas=none' ]]; then
    printf 'scope=disposable-QEMU\nstatus=FAILED\nreason=no_exact_native_rejection_and_live_canvas_reopen\n' | tee "$proof"
    exit 1
fi
printf 'scope=disposable-QEMU\nstatus=FALLBACK_ONLY\nreason=hardware_buffer_import_size\napp_sha256=%s\ntest_sha256=%s\n' "${hashes[0]%% *}" "${hashes[1]%% *}" > "$proof"
grep -Ex "$marker" "$tmp" | tee -a "$proof"
