#!/usr/bin/env bash
# Local, opt-in; never clear, uninstall, replace, or change display configuration.
set -euo pipefail
[[ ${VESPER_KEY_LEASE_DISPOSABLE_EMULATOR:-} == 1 && $# == 2 ]] || {
  echo 'Usage on a fresh QEMU emulator: VESPER_KEY_LEASE_DISPOSABLE_EMULATOR=1 smoke_key_lease.sh ARTIFACT_DIR NEW_EVIDENCE_DIR' >&2
  exit 2
}
source "$(dirname "${BASH_SOURCE[0]}")/smoke_emulator_target.sh"
pin_disposable_emulator
pkg=com.shamelessabyss.vesperwake
in=$(realpath -e -- "$1")
out=$2
app=Vesperwake-debug.apk
test=Vesperwake-instrumentation.apk
for name in "$app" "$test"; do
  [[ -f "$in/$name" && ! -L "$in/$name" ]] || { echo "Missing regular artifact: $name" >&2; exit 2; }
done
# Verify only the two named APKs, not arbitrary names from a supplied checksum file.
(
  cd -- "$in"
  for name in "$app" "$test"; do
    awk -v name="$name" 'NF == 2 && length($1) == 64 && $1 !~ /[^0-9a-fA-F]/ && ($2 == name || $2 == "*" name) { print $1 "  " name; n++ } END { if (n != 1) exit 1 }' SHA256SUMS.txt |
      sha256sum --strict --check -
  done
)
pinned_adb() { adb -s "$ANDROID_SERIAL" "$@"; }
installed=$(pinned_adb shell pm list packages -u "$pkg" | tr -d '\r')
if grep -Fxq "package:$pkg" <<<"$installed" || grep -Fxq "package:$pkg.test" <<<"$installed"; then
  echo 'Existing Vesperwake package detected; refusing without changing it.' >&2
  exit 2
fi
mkdir -- "$out" # fail if any previous evidence exists
pinned_adb install "$in/$app"
pinned_adb install -t "$in/$test"
pinned_adb shell input keyevent KEYCODE_WAKEUP
pinned_adb shell wm dismiss-keyguard
pinned_adb shell am start -W -a android.settings.SETTINGS
if ! timeout 150s adb -s "$ANDROID_SERIAL" shell am instrument -w -r -e scenario keyLease -e geometry compact "$pkg.test/$pkg.GenesisSmoke" |
    tee "$out/instrumentation.txt" ||
    ! grep -Fxq KEY_LEASE_SMOKE_PASS < <(tr -d '\r' < "$out/instrumentation.txt") ||
    ! grep -Fxq 'INSTRUMENTATION_CODE: -1' < <(tr -d '\r' < "$out/instrumentation.txt"); then
  pinned_adb logcat -d -t 1000 > "$out/logcat.txt" || true
  exit 1
fi
echo "Key lease smoke passed; evidence: $out/instrumentation.txt"
