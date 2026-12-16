#!/usr/bin/env bash
set -euo pipefail
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
export ANDROID_SERIAL="$serial"
pkg=com.shamelessabyss.vesperwake
mkdir -p evidence/field-pack
adb install -r evidence/Vesperwake-debug.apk
adb install -r -t evidence/Vesperwake-instrumentation.apk
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell wm size 540x1200
adb shell wm density 210
trap 'adb shell wm size reset || true; adb shell wm density reset || true' EXIT
adb shell am start -W -a android.settings.SETTINGS
adb shell am force-stop com.android.launcher3
if ! timeout 150s adb shell am instrument -w -r -e scenario fieldPack -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/instrumentation.txt \
    || ! grep -Fq FIELD_PACK_ANDROID_PASS evidence/field-pack/instrumentation.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/instrumentation.txt; then
    adb exec-out run-as "$pkg" cat files/genesis-field-pack.png > evidence/field-pack/unqualified.png || true
    adb logcat -d -t 1000 > evidence/field-pack/logcat.txt || true
    exit 1
fi
adb exec-out run-as "$pkg" cat files/genesis-field-pack.png > evidence/field-pack/field-pack.png
adb exec-out run-as "$pkg" cat files/genesis-field-workshop.png > evidence/field-pack/workshop.png
file evidence/field-pack/workshop.png | grep -q 'PNG image'
file evidence/field-pack/field-pack.png | grep -q 'PNG image'
# Separate real transaction, on fresh disposable app state only after capturing read-only proof.
qemu=$(adb -s "$serial" shell getprop ro.kernel.qemu | tr -d '\r')
boot=$(adb -s "$serial" shell getprop ro.boot.qemu | tr -d '\r')
[[ "$qemu" == 1 || "$boot" == 1 ]] || exit 2
adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
if ! timeout 155s adb -s "$serial" shell am instrument -w -r -e scenario earnedCraft -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/earned-craft.txt \
    || ! grep -Fxq EARNED_CRAFT_SMOKE_PASS evidence/field-pack/earned-craft.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/earned-craft.txt; then
    adb -s "$serial" logcat -d -t 1000 > evidence/field-pack/earned-craft-logcat.txt || true
    exit 1
fi
adb -s "$serial" exec-out run-as "$pkg" cat files/genesis-earned-craft.png > evidence/field-pack/earned-craft.png
file evidence/field-pack/earned-craft.png | grep -q 'PNG image'
# The Journal fixture expects untouched starting stock and selected Mine.
adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
if ! timeout 150s adb -s "$serial" shell am instrument -w -r -e scenario firstFieldShift -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/first-field-shift.txt \
    || ! grep -Fxq FIRST_FIELD_SHIFT_SMOKE_PASS evidence/field-pack/first-field-shift.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/first-field-shift.txt; then
    adb -s "$serial" logcat -d -t 1000 > evidence/field-pack/first-field-shift-logcat.txt || true
    exit 1
fi
# The preset fixture fails closed on any pre-existing world or active slot.
adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
if ! timeout 150s adb -s "$serial" shell am instrument -w -r -e scenario fieldRouteSeed -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/field-route-seed.txt \
    || ! grep -Fxq FIELD_ROUTE_SEED_SMOKE_PASS evidence/field-pack/field-route-seed.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/field-route-seed.txt; then
    adb -s "$serial" logcat -d -t 1000 > evidence/field-pack/field-route-seed-logcat.txt || true
    exit 1
fi
# Simulate a now-occupied same-seed slot only inside a clean disposable emulator.
adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
if ! timeout 150s adb -s "$serial" shell am instrument -w -r -e scenario staleFieldRouteSeed -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/stale-field-route-seed.txt \
    || ! grep -Fxq STALE_FIELD_ROUTE_SEED_SMOKE_PASS evidence/field-pack/stale-field-route-seed.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/stale-field-route-seed.txt; then
    adb -s "$serial" logcat -d -t 1000 > evidence/field-pack/stale-field-route-seed-logcat.txt || true
    exit 1
fi
# Inspect clean zero-stock entries and recipe math in the native Field Pack.
adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
if ! timeout 150s adb -s "$serial" shell am instrument -w -r -e scenario materialInspection -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/material-inspection.txt \
    || ! grep -Fxq MATERIAL_INSPECTION_SMOKE_PASS evidence/field-pack/material-inspection.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/material-inspection.txt; then
    adb -s "$serial" logcat -d -t 1000 > evidence/field-pack/material-inspection-logcat.txt || true
    exit 1
fi
# Verify the optional seed-six scaffold note against real earned inventory.
adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
if ! timeout 155s adb -s "$serial" shell am instrument -w -r -e scenario scaffoldCheck -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/scaffold-check.txt \
    || ! grep -Fxq SCAFFOLD_CHECK_SMOKE_PASS evidence/field-pack/scaffold-check.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/scaffold-check.txt; then
    adb -s "$serial" logcat -d -t 1000 > evidence/field-pack/scaffold-check-logcat.txt || true
    exit 1
fi
# Read-only navigation and short large-text widgets; no additional save fixture here.
if ! timeout 110s adb -s "$serial" shell am instrument -w -r -e scenario materialNavigation -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/material-navigation.txt \
    || ! grep -Fxq MATERIAL_NAVIGATION_SMOKE_PASS evidence/field-pack/material-navigation.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/material-navigation.txt; then
    adb -s "$serial" logcat -d -t 1000 > evidence/field-pack/material-navigation-logcat.txt || true
    exit 1
fi
# Verify the action receipt separately from the advisory target mark.
adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
if ! timeout 150s adb -s "$serial" shell am instrument -w -r -e scenario buildCommit -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/build-commit.txt \
    || ! grep -Fxq BUILD_COMMIT_SMOKE_PASS evidence/field-pack/build-commit.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/build-commit.txt; then
    adb -s "$serial" logcat -d -t 1000 > evidence/field-pack/build-commit-logcat.txt || true
    exit 1
fi
adb -s "$serial" exec-out run-as "$pkg" cat files/genesis-build-commit-moss-refused.png > evidence/field-pack/build-commit.png
file evidence/field-pack/build-commit.png | grep -q 'PNG image'
# This probe has no on-disk game fixture: run the exact Canvas and cache controls.
if ! timeout 70s adb -s "$serial" shell am instrument -w -r -e scenario rainLampAccent -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/rain-lamp-accent.txt \
    || ! grep -Fxq RAIN_LAMP_ACCENT_SMOKE_PASS evidence/field-pack/rain-lamp-accent.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/rain-lamp-accent.txt; then
    adb -s "$serial" logcat -d -t 1000 > evidence/field-pack/rain-lamp-accent-logcat.txt || true
    exit 1
fi
# Use disposable seed-8 save only: native Aim and Guard are free, Use spends exactly one.
adb -s "$serial" shell pm clear "$pkg" | grep -Fx Success
if ! timeout 175s adb -s "$serial" shell am instrument -w -r -e scenario wispRuntime -e geometry compact "$pkg.test/$pkg.GenesisSmoke" | tee evidence/field-pack/lumen-wisp.txt \
    || ! grep -Fxq WISP_RUNTIME_SMOKE_PASS evidence/field-pack/lumen-wisp.txt \
    || ! grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/field-pack/lumen-wisp.txt; then
    adb -s "$serial" logcat -d -t 1000 > evidence/field-pack/lumen-wisp-logcat.txt || true
    exit 1
fi
adb -s "$serial" exec-out run-as "$pkg" cat files/genesis-wisp-settled.png > evidence/field-pack/lumen-wisp.png
file evidence/field-pack/lumen-wisp.png | grep -q 'PNG image'
sha256sum evidence/field-pack/field-pack.png evidence/field-pack/workshop.png evidence/field-pack/earned-craft.png evidence/field-pack/build-commit.png evidence/field-pack/lumen-wisp.png > evidence/field-pack/SHA256SUMS.txt
