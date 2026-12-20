#!/usr/bin/env bash
set -euo pipefail
ns=com.shamelessabyss.vesperwake
pkg="${VESPER_TEST_PACKAGE:-$ns}"
case "$pkg" in
  "$ns"|"$ns.preview.genesis") ;;
  *) echo 'Unexpected Android smoke package' >&2; exit 1 ;;
esac
(cd evidence; sha256sum --strict -c SHA256SUMS.txt)
adb install -r evidence/Vesperwake-debug.apk
adb install -r -t evidence/Vesperwake-instrumentation.apk
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
# Disposable hosted emulator only: same compact dp size with one-quarter of the software pixels.
geometry="${VESPER_TEST_GEOMETRY:-compact}"
case "$geometry" in
  compact) screen=540x1200; density=210 ;;
  wide) screen=1000x820; density=160 ;;
  *) echo "Unknown test viewport: $geometry" >&2; exit 1 ;;
esac
adb shell wm size "$screen"
adb shell wm density "$density"
# Quickstep's widget ANR blocked focus on this disposable emulator. Use the real Settings
# activity as the background task for the pause/reopen test and stop only the launcher.
# Do not suppress game ANRs or bypass input dispatch.
adb shell am start -W -a android.settings.SETTINGS
adb shell am force-stop com.android.launcher3
# A dead guest cannot answer a diagnostic query. Bound each capture and
# restore so the runner can keep the original instrumentation failure.
trap 'timeout 12s adb shell wm size reset || true; timeout 12s adb shell wm density reset || true' EXIT
sleep 3
if ! timeout 150s adb shell am instrument -w -r -e geometry "$geometry" "$pkg.test/$ns.GenesisSmoke" | tee evidence/instrumentation.txt \
  || ! grep -q 'GENESIS_SMOKE_PASS' evidence/instrumentation.txt \
  || ! grep -q 'INSTRUMENTATION_CODE: -1' evidence/instrumentation.txt; then
  timeout 15s adb exec-out screencap -p > evidence/smoke-failed.png || true
  timeout 15s adb logcat -d -t 1000 > evidence/logcat-on-failure.txt || true
  timeout 15s adb shell dumpsys activity activities | grep -E 'ResumedActivity' || true
  grep -E 'AndroidRuntime|INSTRUMENTATION|Vesperwake|FATAL EXCEPTION' evidence/logcat-on-failure.txt | tail -60 || true
  exit 1
fi
adb logcat -d -b events > evidence/android-events.txt
if grep -E 'am_anr.*com[.]shamelessabyss[.]vesperwake' evidence/android-events.txt; then
  echo 'Vesperwake ANR on emulator' >&2
  exit 1
fi
adb exec-out run-as "$pkg" cat files/genesis-smoke.png > evidence/gameplay.png
adb exec-out run-as "$pkg" cat files/dual-stick.png > evidence/dual-stick.png
adb exec-out run-as "$pkg" cat files/vesperwake-world-v1.bin > evidence/saved.bin
python3 - <<'PY'
from pathlib import Path
import struct,zlib
for path in ['evidence/gameplay.png','evidence/dual-stick.png']:
    png=Path(path)
    assert png.stat().st_size>10000 and png.open('rb').read(8)==b'\x89PNG\r\n\x1a\n'
b=Path('evidence/saved.bin').read_bytes()
assert len(b)>=74 and struct.unpack_from('>II',b)==(0x56535052,3)
clock,tool,crc=struct.unpack_from('>qBI',b,len(b)-13)
assert clock>0 and tool in (0,1) and crc==zlib.crc32(b[:-4])
PY
adb shell am force-stop "$pkg"
adb shell am start -W -n "$pkg/$ns.MainActivity"
adb shell pidof "$pkg" | grep -Eq '[0-9]'
