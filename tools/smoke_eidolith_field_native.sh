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
proof=evidence/field-runtime-result.txt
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
timeout --kill-after=5s 100s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e eidolithFieldNativeTerrain true \
    "$lab.test/$runner" | tr -d '\r' > "$tmp"
statuses=("${PIPESTATUS[@]}")
set -e
# Preserve bounded, fixed-vocabulary lab-only Vulkan evidence without changing gates.
diagnostic=evidence/field-native-diagnostic.txt
timeout --kill-after=2s 8s adb -s "$ANDROID_SERIAL" logcat -d -v raw -s VesperEidField:I |
    tr -d '\r' |
    awk 'n < 12 && /^EIDOLITH_FIELD_NATIVE: phase=(open|submit|poll) status=(1|-[1-6]) reason=[a-z0-9_]+ atlas=[a-z0-9_]+$/ && length($0) <= 160 {print; ++n}' > "$diagnostic" || true
cat "$diagnostic"
# Timeout breadcrumbs are diagnostic only. No frame or stage can satisfy the native gate.
timeline=evidence/field-strict-timeline.txt
timeout --kill-after=2s 8s adb -s "$ANDROID_SERIAL" logcat -d -v raw -s VesperEidStrict:I |
    tr -d '\r' |
    awk 'n < 55 && length($0) <= 300 && (/^EIDOLITH_FIELD_STRICT_STAGE: phase=[a-z-]+$/ ||
        /^EIDOLITH_FIELD_STRICT_WATCH: sample=[12] phase=[a-z-]+ role=(main|instrumentation) state=[A-Z_]+$/ ||
        /^EIDOLITH_FIELD_STRICT_FRAME: sample=[12] role=(main|instrumentation) index=[0-7] method=[A-Za-z0-9_.$<>-]+$/ ||
        /^EIDOLITH_FIELD_STARTUP: phase=(activity-pre-created|activity-created|activity-resumed|initial-pre-draw)$/ ||
        /^EIDOLITH_FIELD_FIRST_FRAME: sample=[1-3] dropped=[0-9]+ first=(-1|[01]) total_ns=(-1|[0-9]+) layout_ns=(-1|[0-9]+) draw_ns=(-1|[0-9]+) sync_ns=(-1|[0-9]+) issue_ns=(-1|[0-9]+) swap_ns=(-1|[0-9]+) gpu_ns=(-1|[0-9]+)$/) {print; ++n}' > "$timeline" || true
cat "$timeline"
grep -E '^INSTRUMENTATION_(STATUS|STATUS_CODE|CODE):|^EIDOLITH_' "$tmp" | head -45 || true
if [[ ${statuses[0]} != 0 || ${statuses[1]} != 0 ||
      $(grep -Ec '^INSTRUMENTATION_CODE:' "$tmp" || true) != 1 ]] ||
   ! grep -Fxq 'INSTRUMENTATION_CODE: -1' "$tmp"; then
    printf 'scope=disposable-QEMU\nstatus=FAILED\ninstrument_exit=%s\n' "${statuses[0]}" | tee "$proof"
    exit 1
fi
marker='^EIDOLITH_LIVE_NATIVE_FIELD_TERRAIN_PASS: seed=8; visibleGpuDraws=[1-9][0-9]*; zero-GPU warm Canvas fallback hits=[1-9][0-9]*$'
if [[ $(grep -Ec "$marker" "$tmp" || true) != 1 ]]; then
    printf 'scope=disposable-QEMU\nstatus=FAILED\nreason=no_unique_actual_native_draw_and_fallback\n' | tee "$proof"
    exit 1
fi
printf 'scope=disposable-QEMU\nstatus=PASS\napp_sha256=%s\ntest_sha256=%s\n' "${hashes[0]%% *}" "${hashes[1]%% *}" > "$proof"
grep -Ex "$marker" "$tmp" | tee -a "$proof"
