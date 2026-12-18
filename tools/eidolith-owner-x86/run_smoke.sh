#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
: "${RUNNER_TEMP:?}" "${OWNER_SOURCE:?}" "${OWNER_ROUTE_SHA256:?}"
bundle="$RUNNER_TEMP/eidolith-owner-x86-pair"
pkg=com.shamelessabyss.vesperwake.preview.eidolith
runner="$pkg.test/com.shamelessabyss.vesperwake.eidolith.EidolithStrataFixtureSmoke"
[[ -s "$bundle/APK-qualification.json" ]] || exit 2
(cd "$bundle"; sha256sum --strict -c SHA256SUMS.txt)
python3 - "$bundle" "$OWNER_SOURCE" "$OWNER_ROUTE_SHA256" <<'PY'
import hashlib, json, pathlib, sys
root, rev, route = pathlib.Path(sys.argv[1]), *sys.argv[2:]
q = json.loads((root / "APK-qualification.json").read_text())
def digest(f):
    with (root / f).open("rb") as r:
        return hashlib.file_digest(r, "sha256").hexdigest()
assert q.get("qualification") == "disposable-x86-qemu-packaging-only"
assert q.get("source_revision") == rev and q.get("route_sha256") == route
assert q.get("abi") == "x86_64"
assert q.get("apk_sha256") == digest("app-debug.apk")
assert q.get("test_apk_sha256") == digest("app-debug-androidTest.apk")
PY
mapfile -t emulators < <(adb devices | awk '$2=="device" {print $1}')
[[ "${#emulators[@]}" = 1 && "${emulators[0]}" =~ ^emulator-[0-9]+$ ]]
a=(adb -s "${emulators[0]}")
prop() { "${a[@]}" shell getprop "$1" | tr -d '\r'; }
[[ "$(prop ro.kernel.qemu)" = 1 || "$(prop ro.boot.qemu)" = 1 ]]
[[ "$(prop ro.product.cpu.abi)" = x86_64 ]]
if "${a[@]}" shell pm list packages | tr -d '\r' | grep -Fx "package:$pkg"; then
  echo 'Owner preview already installed; refusing reuse' >&2; exit 2
fi
"${a[@]}" shell input keyevent 82
"${a[@]}" shell settings put system accelerometer_rotation 0
"${a[@]}" shell settings put system user_rotation 1
"${a[@]}" install "$bundle/app-debug.apk"
"${a[@]}" install -t "$bundle/app-debug-androidTest.apk"
# Sample only the existing disposable startup window; failure to classify never alters the fixture.
# Do not focus, dismiss, launch a different activity, or save raw dumpsys/logcat.
here="$(cd "$(dirname "$0")" && pwd)"
bash "$here/sample_window_categories.sh" "${emulators[0]}" "$bundle/window-owner-category.tsv" &
sampler=$!
cleanup_trace() {
    kill "$sampler" 2>/dev/null || true
    wait "$sampler" 2>/dev/null || true
}
trap cleanup_trace EXIT
# 55s intro + up to 16 interactions at 25s, two 8s fences and the 2.2s capture
# = 473.2s of explicit inner budgets. Keep a bounded allowance for framework overhead.
timeout 540 "${a[@]}" shell am instrument -w -e eidolithOwnerFieldHosted true "$runner"   | tee "$bundle/hosted-smoke.txt"
check="$bundle/hosted-smoke.txt"
test "$(grep -c "EIDOLITH_OWNER_FIELD_HOSTED_PASS source=$OWNER_SOURCE " "$check")" = 1
grep -q '^INSTRUMENTATION_CODE: -1' "$check"
if grep -Eq 'EIDOLITH_OWNER_FIELD_HOSTED_FAIL|INSTRUMENTATION_FAILED|shortMsg=' "$check"; then exit 1; fi
