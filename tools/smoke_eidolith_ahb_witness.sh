#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && ${VESPER_DISPOSABLE_EMULATOR:-} == 1 ]] || exit 2
source tools/smoke_emulator_target.sh
# Bound the common target preflight without changing shared runner semantics.
adb() { command timeout --kill-after=2s 8s adb "$@"; }
pin_disposable_emulator
unset -f adb
dir=evidence/ahb-apks
proof=evidence/ahb-runtime-result.txt
lab=com.shamelessabyss.vesperwake.eidolithstratalab
runner=com.shamelessabyss.vesperwake.eidolith.EidolithStrataFixtureSmoke
adb_task=(timeout --kill-after=3s 12s adb -s "$ANDROID_SERIAL")
[[ ! -e "$proof" ]] || exit 2
list=$("${adb_task[@]}" shell pm list packages -u --user 0 | tr -d '\r')
if grep -Fxq "package:$lab" <<<"$list" || grep -Fxq "package:$lab.test" <<<"$list"; then
    echo "AHB witness refused: disposable test packages already exist" >&2
    exit 2
fi
app=Vesperwake-Eidol-AHB-x86_64-debug.apk
test_apk=Vesperwake-Eidol-AHB-x86_64-test.apk
# Reject redirected/unexpected manifest names before opening any listed file.
for file in SHA256SUMS.txt "$app" "$test_apk"; do
    [[ -f "$dir/$file" && ! -L "$dir/$file" ]] || exit 2
done
mapfile -t hashes < "$dir/SHA256SUMS.txt"
[[ ${#hashes[@]} == 2 &&
   "${hashes[0]}" =~ ^[a-f0-9]{64}"  $app"$ &&
   "${hashes[1]}" =~ ^[a-f0-9]{64}"  $test_apk"$ ]] || exit 2
(cd "$dir"; sha256sum --strict -c SHA256SUMS.txt)
timeout --kill-after=5s 60s adb -s "$ANDROID_SERIAL" install "$dir/$app" | grep -Fx Success
timeout --kill-after=5s 60s adb -s "$ANDROID_SERIAL" install -t "$dir/$test_apk" | grep -Fx Success
tmp=$(mktemp)
trap 'rm -f -- "$tmp"' EXIT

sentinel_pass='EIDOLITH_ANDROID_AHB_PASS: 63 exact imported pixels after producer retirement; original WSI observed'
sentinel_unsupported='EIDOLITH_ANDROID_AHB_UNSUPPORTED: original WSI observed'
terrain_pass='EIDOLITH_ANDROID_TERRAIN_COPY_PASS: 147456 canonical premultiplied RGBA bytes after producer retirement; original WSI observed'
terrain_unsupported='EIDOLITH_ANDROID_TERRAIN_COPY_UNSUPPORTED: original WSI observed'

run_scenario() {
    local selector=$1 expected=$2 unsupported=$3 code recognized
    local -a statuses
    set +e
    timeout --kill-after=5s 90s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e "$selector" true \
        "$lab.test/$runner" | tr -d '\r' > "$tmp"
    statuses=("${PIPESTATUS[@]}")
    set -e
    code=$(grep -E '^INSTRUMENTATION_CODE: [-0-9]+$' "$tmp" || true)
    recognized=$(grep -Ec '^EIDOLITH_ANDROID_(AHB|TERRAIN_COPY)_.*$' "$tmp" || true)
    scenario_status=FAILED
    scenario_exit=${statuses[0]}
    if [[ ${statuses[0]} == 0 && ${statuses[1]} == 0 && "$code" == 'INSTRUMENTATION_CODE: -1' && "$recognized" == 1 ]]; then
        if grep -Fxq "$expected" "$tmp"; then
            scenario_status=PASS
        elif grep -Fxq "$unsupported" "$tmp"; then
            scenario_status=UNSUPPORTED
        fi
    fi
}

# A failed sentinel is a hard stop; an explicitly clean unsupported result is
# still followed by an independent terrain attempt. Neither is a global pass.
run_scenario eidolithAhbWitness "$sentinel_pass" "$sentinel_unsupported"
sentinel_status=$scenario_status sentinel_exit=$scenario_exit
terrain_status=NOT_RUN terrain_exit=none
if [[ "$sentinel_status" != FAILED ]]; then
    run_scenario eidolithTerrainCopy "$terrain_pass" "$terrain_unsupported"
    terrain_status=$scenario_status terrain_exit=$scenario_exit
fi

install_hash=${hashes[0]%% *}
test_hash=${hashes[1]%% *}
status=FAILED
if [[ "$sentinel_status" == PASS && "$terrain_status" == PASS ]]; then
    status=PASS
elif [[ "$sentinel_status" != FAILED && "$terrain_status" != FAILED && "$terrain_status" != NOT_RUN ]]; then
    status=UNSUPPORTED
fi
{
    printf 'scope=disposable-QEMU\nstatus=%s\napp_sha256=%s\ntest_sha256=%s\n' "$status" "$install_hash" "$test_hash"
    printf 'sentinel_status=%s\nsentinel_instrument_exit=%s\nterrain_status=%s\nterrain_instrument_exit=%s\n' \
        "$sentinel_status" "$sentinel_exit" "$terrain_status" "$terrain_exit"
    case "$sentinel_status" in
        PASS) printf '%s\n' "$sentinel_pass" ;;
        UNSUPPORTED) printf '%s\n' "$sentinel_unsupported" ;;
    esac
    case "$terrain_status" in
        PASS) printf '%s\n' "$terrain_pass" ;;
        UNSUPPORTED) printf '%s\n' "$terrain_unsupported" ;;
    esac
} | tee "$proof"
case "$status" in
    PASS) exit 0 ;;
    UNSUPPORTED) exit 3 ;;
    FAILED) exit 1 ;;
esac
