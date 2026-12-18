#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
[[ ${RUNNER_ENVIRONMENT:-} == github-hosted && ${GITHUB_ACTIONS:-} == true && ${VESPER_DISPOSABLE_EMULATOR:-} == 1 ]] || exit 2
[[ ${GITHUB_EVENT_NAME:-} == push && ${GITHUB_REPOSITORY:-} == ShamelesAbyss/Vesperwake &&
   ${GITHUB_REF:-} == refs/heads/engine/eidolith-ahb-export-qa ]] || exit 2
source tools/smoke_emulator_target.sh
adb() { command timeout --kill-after=2s 8s adb "$@"; }
pin_disposable_emulator
unset -f adb
dir=evidence/ahb-export-qemu-apks
out=evidence/ahb-export-qemu-runtime
mkdir -p "$out"
lab=com.shamelessabyss.vesperwake.eidolithstratalab
runner=com.shamelessabyss.vesperwake.eidolith.EidolithStrataFixtureSmoke
app=EIDOLITH-Export-QEMU-debug.apk
test=EIDOLITH-Export-QEMU-test.apk
for file in GIT-COMMIT.txt SHA256SUMS.txt "$app" "$test"; do
    [[ -f "$dir/$file" && ! -L "$dir/$file" ]] || exit 2
done
sha=$(git rev-parse HEAD)
[[ "$sha" == "$(cat "$dir/GIT-COMMIT.txt")" ]] || exit 2
mapfile -t hashes < "$dir/SHA256SUMS.txt"
[[ ${#hashes[@]} == 2 &&
   "${hashes[0]}" =~ ^[a-f0-9]{64}"  $app"$ &&
   "${hashes[1]}" =~ ^[a-f0-9]{64}"  $test"$ ]] || exit 2
(cd "$dir"; sha256sum --strict -c SHA256SUMS.txt)
adb_task=(timeout --kill-after=3s 12s adb -s "$ANDROID_SERIAL")
list=$("${adb_task[@]}" shell pm list packages -u --user 0 | tr -d '\r')
if grep -Fxq "package:$lab" <<<"$list" || grep -Fxq "package:$lab.test" <<<"$list"; then
    echo "Export proof refused: disposable package IDs already exist." >&2; exit 2
fi
timeout --kill-after=5s 60s adb -s "$ANDROID_SERIAL" install "$dir/$app" | grep -Fx Success
timeout --kill-after=5s 60s adb -s "$ANDROID_SERIAL" install -t "$dir/$test" | grep -Fx Success
run_scenario() {
    local route=$1 selector=$2
    set +e
    timeout --kill-after=5s 75s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e "$selector" true \
        "$lab.test/$runner" > "$out/$route.txt" 2>&1
    result=$?
    set -e
}
run_scenario import eidolithAhbWitness
import_exit=$result
# Reset the process between selectors. Never clear user data or access hardware.
"${adb_task[@]}" shell am force-stop "$lab.test"
"${adb_task[@]}" shell am force-stop "$lab"
run_scenario export eidolithAhbExportSmoke
export_exit=$result
extra=()
case "${VESPER_EIDOLITH_EXPORT_TERRAIN_QA:-0}" in
  0) ;;
  1)
    "${adb_task[@]}" shell am force-stop "$lab.test"
    "${adb_task[@]}" shell am force-stop "$lab"
    run_scenario terrain eidolithAhbExportTerrain
    extra=(--terrain-exit "$result")
    ;;
  *) exit 2 ;;
esac
python3 -I tools/eidolith_ahb_export_qemu_result.py "$out" "$sha" "${hashes[0]%% *}" \
    "${hashes[1]%% *}" "$import_exit" "$export_exit" "${extra[@]}" | tee "$out/RESULT.json"
