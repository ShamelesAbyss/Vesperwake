#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
[[ ${RUNNER_ENVIRONMENT:-} == github-hosted && ${GITHUB_ACTIONS:-} == true &&
   ${VESPER_DISPOSABLE_EMULATOR:-} == 1 && ${GITHUB_EVENT_NAME:-} == push &&
   ${GITHUB_REPOSITORY:-} == ShamelesAbyss/Vesperwake &&
   ${GITHUB_REF:-} == refs/heads/engine/eidolith-field-export-trace-qa ]] || exit 2
source tools/smoke_emulator_target.sh
adb() { command timeout --kill-after=2s 8s adb "$@"; }
pin_disposable_emulator
unset -f adb
dir=evidence/field-apks
out=evidence/field-export-trace
lab=com.shamelessabyss.vesperwake.preview.eidolith
runner=com.shamelessabyss.vesperwake.eidolith.EidolithStrataFixtureSmoke
app=Vesperwake-Eidol-Field-x86_64-debug.apk
test_apk=Vesperwake-Eidol-Field-x86_64-test.apk
adb_task=(timeout --kill-after=2s 12s adb -s "$ANDROID_SERIAL")
[[ ! -e "$out" ]] || exit 2
mkdir -p "$out"
for path in SHA256SUMS.txt GIT-COMMIT.txt GIT-TREE.txt "$app" "$test_apk"; do
    [[ -f "$dir/$path" && ! -L "$dir/$path" ]] || exit 2
done
[[ $(git rev-parse HEAD) == "$(cat "$dir/GIT-COMMIT.txt")" &&
   $(git rev-parse 'HEAD^{tree}') == "$(cat "$dir/GIT-TREE.txt")" ]] || exit 2
git merge-base --is-ancestor ec3c237d9f5f267faebbea0387091e60a639da65 HEAD
mapfile -t sums < "$dir/SHA256SUMS.txt"
[[ ${#sums[@]} == 2 && "${sums[0]}" =~ ^[a-f0-9]{64}"  $app"$ &&
   "${sums[1]}" =~ ^[a-f0-9]{64}"  $test_apk"$ ]] || exit 2
(cd "$dir"; sha256sum --strict -c SHA256SUMS.txt)
installed=$("${adb_task[@]}" shell pm list packages -u --user 0 | tr -d '\r')
if grep -Fxq "package:$lab" <<<"$installed" || grep -Fxq "package:$lab.test" <<<"$installed"; then
    echo 'Refused nonfresh Field diagnostic package.' >&2
    exit 2
fi
timeout --kill-after=5s 60s adb -s "$ANDROID_SERIAL" install "$dir/$app" | grep -Fx Success
timeout --kill-after=5s 60s adb -s "$ANDROID_SERIAL" install -t "$dir/$test_apk" | grep -Fx Success
instrument_exit=0
timeout --kill-after=3s 60s adb -s "$ANDROID_SERIAL" shell am instrument -w -r \
    -e eidolithFieldExportTrace true "$lab.test/$runner" > "$out/instrumentation.txt" 2>&1 || instrument_exit=$?
timeout --kill-after=2s 8s adb -s "$ANDROID_SERIAL" logcat -d -v raw -s EidolithFieldNative:I \
    | tr -d '\r' | awk 'n<8 && /^EIDOLITH_FIELD_NATIVE_ROUTE:/ {
        if ($0 ~ /^EIDOLITH_FIELD_NATIVE_ROUTE: vulkan_owned_ahb_export (candidate_ready|first_queued|first_fence_completed)$/) print
        else print "EIDOLITH_FIELD_NATIVE_ROUTE: unrecognized"
        ++n
    }' > "$out/route.txt" || true
python3 -I - "$out" "${sums[0]%% *}" "$instrument_exit" "$(git rev-parse HEAD)" <<'PY'
import json,sys
from pathlib import Path
root=Path(sys.argv[1]); apk=sys.argv[2]; adb_exit=int(sys.argv[3]); source=sys.argv[4]
lines=(root/"instrumentation.txt").read_text().splitlines()
tags=[s.removeprefix("EIDOLITH_FIELD_EXPORT_TRACE_JSON: ") for s in lines if s.startswith("EIDOLITH_FIELD_EXPORT_TRACE_JSON: ")]
codes=[s for s in lines if s.startswith("INSTRUMENTATION_CODE:")]
expected=["EIDOLITH_FIELD_NATIVE_ROUTE: vulkan_owned_ahb_export "+k for k in
          ("candidate_ready","first_queued","first_fence_completed")]
with (root/"PROVENANCE.json").open("w") as f:
    json.dump({"source_commit":source,"apk_sha256":apk,"adb_exit":adb_exit,"instrumentation_codes":codes,
               "exact_vulkan_owned_export_route":(root/"route.txt").read_text().splitlines()==expected},f,indent=2)
assert adb_exit==0 and len(tags)==1, "Missing exact instrumentation trace"
record=json.loads(tags[0])
assert record.get("apk_sha256")==apk, "Instrumented APK identity mismatch"
with (root/"trace.json").open("w") as f:
    json.dump(record,f,indent=2)
if codes!=["INSTRUMENTATION_CODE: -1"] or (root/"route.txt").read_text().splitlines()!=expected:
    raise SystemExit("Partial trace only: failed to retire or verify exact owned route")
PY
python3 -I tests/eidolith_live_export_trace.py "$out/trace.json" | tee "$out/RESULT.json"
