#!/usr/bin/env bash
set -euo pipefail
# A disconnected guest may leave ordinary adb calls in "waiting for device".
# Keep diagnostics and the EXIT trap bounded as well as the test itself.
field_adb() { timeout --kill-after=3s 35s adb "$@"; }
field_diagnostic() { timeout --kill-after=2s 8s adb "$@"; }
serial=$(field_adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
export ANDROID_SERIAL="$serial"
pkg=com.shamelessabyss.vesperwake
mkdir -p evidence/field-pack
qemu=$(field_adb -s "$serial" shell getprop ro.kernel.qemu | tr -d '\r')
boot=$(field_adb -s "$serial" shell getprop ro.boot.qemu | tr -d '\r')
[[ "$qemu" == 1 || "$boot" == 1 ]] || exit 2
field_adb install -r evidence/Vesperwake-debug.apk
field_adb install -r -t evidence/Vesperwake-instrumentation.apk
field_adb shell input keyevent KEYCODE_WAKEUP
field_adb shell wm dismiss-keyguard
trap 'field_diagnostic shell wm size reset || true; field_diagnostic shell wm density reset || true' EXIT
field_adb shell wm size 540x1200
field_adb shell wm density 210
# The instrumented activity launches its own task. Do not churn system-app
# windows after a display resize; record the resulting geometry instead.
field_adb get-state | tee evidence/field-pack/device-state.txt | grep -Fxq device
field_adb shell wm size | tr -d '\r' | tee evidence/field-pack/display-size.txt | grep -Fxq 'Override size: 540x1200'
field_adb shell wm density | tr -d '\r' | tee evidence/field-pack/display-density.txt | grep -Fxq 'Override density: 210'
if ! timeout --kill-after=5s 150s adb shell am instrument -w -r -e scenario fieldPack -e geometry compact "$pkg.test/$pkg.GenesisSmoke" 2>&1 | tee evidence/field-pack/instrumentation.txt \
    || ! grep -Fq FIELD_PACK_ANDROID_PASS evidence/field-pack/instrumentation.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/instrumentation.txt; then
    field_diagnostic exec-out run-as "$pkg" cat files/genesis-field-pack.png > evidence/field-pack/unqualified.png || true
    field_diagnostic shell dumpsys window windows > evidence/field-pack/windows.txt || true
    field_diagnostic exec-out screencap -p > evidence/field-pack/diagnostic-screen.png || true
    field_diagnostic logcat -d -t 3000 > evidence/field-pack/logcat.txt || true
    exit 1
fi
field_adb exec-out run-as "$pkg" cat files/genesis-field-pack.png > evidence/field-pack/field-pack.png
field_adb exec-out run-as "$pkg" cat files/genesis-field-workshop.png > evidence/field-pack/workshop.png
file evidence/field-pack/workshop.png | grep -q 'PNG image'
file evidence/field-pack/field-pack.png | grep -q 'PNG image'
# Separate real transaction, on fresh disposable app state only after capturing read-only proof.
field_adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
if ! timeout --kill-after=5s 155s adb -s "$serial" shell am instrument -w -r -e scenario earnedCraft -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/earned-craft.txt \
    || ! grep -Fxq EARNED_CRAFT_SMOKE_PASS evidence/field-pack/earned-craft.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/earned-craft.txt; then
    field_diagnostic -s "$serial" logcat -d -t 1000 > evidence/field-pack/earned-craft-logcat.txt || true
    exit 1
fi
field_adb -s "$serial" exec-out run-as "$pkg" cat files/genesis-earned-craft.png > evidence/field-pack/earned-craft.png
file evidence/field-pack/earned-craft.png | grep -q 'PNG image'
# The Journal fixture expects untouched starting stock and selected Mine.
field_adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
if ! timeout --kill-after=5s 150s adb -s "$serial" shell am instrument -w -r -e scenario firstFieldShift -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/first-field-shift.txt \
    || ! grep -Fxq FIRST_FIELD_SHIFT_SMOKE_PASS evidence/field-pack/first-field-shift.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/first-field-shift.txt; then
    field_diagnostic -s "$serial" logcat -d -t 1000 > evidence/field-pack/first-field-shift-logcat.txt || true
    exit 1
fi
# The preset fixture fails closed on any pre-existing world or active slot.
field_adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
if ! timeout --kill-after=5s 150s adb -s "$serial" shell am instrument -w -r -e scenario fieldRouteSeed -e geometry compact "$pkg.test/$pkg.GenesisSmoke" 2>&1 | tee evidence/field-pack/field-route-seed.txt \
    || ! grep -Fxq FIELD_ROUTE_SEED_SMOKE_PASS evidence/field-pack/field-route-seed.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/field-route-seed.txt; then
    field_diagnostic -s "$serial" logcat -d -t 1000 > evidence/field-pack/field-route-seed-logcat.txt || true
    field_diagnostic -s "$serial" shell dumpsys window windows > evidence/field-pack/field-route-seed-windows.txt || true
    field_diagnostic -s "$serial" exec-out screencap -p > evidence/field-pack/field-route-seed-failure.png || true
    exit 1
fi
# Simulate a now-occupied same-seed slot only inside a clean disposable emulator.
field_adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
if ! timeout --kill-after=5s 150s adb -s "$serial" shell am instrument -w -r -e scenario staleFieldRouteSeed -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/stale-field-route-seed.txt \
    || ! grep -Fxq STALE_FIELD_ROUTE_SEED_SMOKE_PASS evidence/field-pack/stale-field-route-seed.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/stale-field-route-seed.txt; then
    field_diagnostic -s "$serial" logcat -d -t 1000 > evidence/field-pack/stale-field-route-seed-logcat.txt || true
    exit 1
fi
# These independent proofs use isolated synthetic state. Record failures, run the
# other proofs, then fail the same workflow if any required scenario failed.
failure=0
# Inspect clean zero-stock entries and recipe math in the native Field Pack.
field_adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
if ! timeout --kill-after=5s 150s adb -s "$serial" shell am instrument -w -r -e scenario materialInspection -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/material-inspection.txt \
    || ! grep -Fxq MATERIAL_INSPECTION_SMOKE_PASS evidence/field-pack/material-inspection.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/material-inspection.txt; then
    field_diagnostic -s "$serial" logcat -d -t 1000 > evidence/field-pack/material-inspection-logcat.txt || true
    field_diagnostic -s "$serial" exec-out screencap -p > evidence/field-pack/material-inspection-failure.png || true
    field_diagnostic -s "$serial" exec-out run-as "$pkg" cat files/genesis-related-confirm-unavailable.png > evidence/field-pack/material-related-modal.png || true
    failure=1
fi
# Verify the optional seed-six scaffold note against real earned inventory.
field_adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
if ! timeout --kill-after=5s 155s adb -s "$serial" shell am instrument -w -r -e scenario scaffoldCheck -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/scaffold-check.txt \
    || ! grep -Fxq SCAFFOLD_CHECK_SMOKE_PASS evidence/field-pack/scaffold-check.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/scaffold-check.txt; then
    field_diagnostic -s "$serial" logcat -d -t 1000 > evidence/field-pack/scaffold-check-logcat.txt || true
    exit 1
fi
# Use fresh test state for the independent read-only navigation and large-text proof.
field_adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
if ! timeout --kill-after=5s 110s adb -s "$serial" shell am instrument -w -r -e scenario materialNavigation -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/material-navigation.txt \
    || ! grep -Fxq MATERIAL_NAVIGATION_SMOKE_PASS evidence/field-pack/material-navigation.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/material-navigation.txt; then
    field_diagnostic -s "$serial" logcat -d -t 1000 > evidence/field-pack/material-navigation-logcat.txt || true
    field_diagnostic -s "$serial" exec-out screencap -p > evidence/field-pack/material-navigation-failure.png || true
    field_diagnostic -s "$serial" exec-out run-as "$pkg" cat files/genesis-material-inspector-keyboard-failure.png > evidence/field-pack/material-keyboard-modal.png || true
    failure=1
fi
# Verify the action receipt separately from the advisory target mark.
field_adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
if ! timeout --kill-after=5s 150s adb -s "$serial" shell am instrument -w -r -e scenario buildCommit -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/build-commit.txt \
    || ! grep -Fxq BUILD_COMMIT_SMOKE_PASS evidence/field-pack/build-commit.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/build-commit.txt; then
    field_diagnostic -s "$serial" logcat -d -t 1000 > evidence/field-pack/build-commit-logcat.txt || true
    exit 1
fi
field_adb -s "$serial" exec-out run-as "$pkg" cat files/genesis-build-commit-moss-refused.png > evidence/field-pack/build-commit.png
file evidence/field-pack/build-commit.png | grep -q 'PNG image'
# This probe has no on-disk game fixture: run the exact Canvas and cache controls.
if ! timeout --kill-after=5s 70s adb -s "$serial" shell am instrument -w -r -e scenario rainLampAccent -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/rain-lamp-accent.txt \
    || ! grep -Fxq RAIN_LAMP_ACCENT_SMOKE_PASS evidence/field-pack/rain-lamp-accent.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/rain-lamp-accent.txt; then
    field_diagnostic -s "$serial" logcat -d -t 1000 > evidence/field-pack/rain-lamp-accent-logcat.txt || true
    exit 1
fi
# Use disposable seed-8 save only: native Aim and Guard are free, Use spends exactly one.
field_adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
if ! timeout --kill-after=5s 175s adb -s "$serial" shell am instrument -w -r -e scenario wispRuntime -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/lumen-wisp.txt \
    || ! grep -Fxq WISP_RUNTIME_SMOKE_PASS evidence/field-pack/lumen-wisp.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/lumen-wisp.txt; then
    field_diagnostic -s "$serial" logcat -d -t 1000 > evidence/field-pack/lumen-wisp-logcat.txt || true
    exit 1
fi
field_adb -s "$serial" exec-out run-as "$pkg" cat files/genesis-wisp-settled.png > evidence/field-pack/lumen-wisp.png
file evidence/field-pack/lumen-wisp.png | grep -q 'PNG image'
sha256sum evidence/field-pack/field-pack.png evidence/field-pack/workshop.png evidence/field-pack/earned-craft.png evidence/field-pack/build-commit.png evidence/field-pack/lumen-wisp.png > evidence/field-pack/SHA256SUMS.txt
exit "$failure"
