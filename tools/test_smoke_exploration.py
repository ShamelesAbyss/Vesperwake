#!/usr/bin/env python3
"""Credential-free fake-ADB checks; does not run Android or install any APK."""
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile

RUNNER = Path(__file__).with_name("smoke_exploration.sh")
FAKE = r'''#!/bin/bash
set -eu
[[ $1 == -s && $2 == emulator-5554 ]] || exit 99
shift 2
echo "$*" >> "$FAKE_LOG"
case "$*" in
  get-serialno) echo emulator-5554 ;;
  'shell getprop ro.kernel.qemu'|'shell getprop ro.boot.qemu')
      [[ $CASE == nonqemu ]] && echo 0 || echo 1 ;;
  'shell pm list packages -u com.shamelessabyss.vesperwake')
      if [[ $CASE == installed ]]; then echo package:com.shamelessabyss.vesperwake.preview.genesis; fi ;;
  install\ *) [[ $CASE != installDenied ]] ;;
  'shell input keyevent KEYCODE_WAKEUP'|'shell wm dismiss-keyguard') : ;;
  'shell am instrument -w -r -e scenario '*) 
      actual=compact-540x1200-sw412-dpi210
      if [[ $CASE == wide ]]; then actual=wide-1000x820-sw412-dpi160; fi
      if [[ $CASE == fakeAspect ]]; then actual=compact-1000x820-sw412-dpi160; fi
      if [[ $CASE != missingGeometry ]]; then
        if [[ $CASE == reversedGeometry ]]; then
          echo "INSTRUMENTATION_STATUS: stage=exploration-viewport-end-$actual"
        fi
        echo "INSTRUMENTATION_STATUS: stage=exploration-viewport-begin-$actual"
        end=$actual
        if [[ $CASE == changedGeometry ]]; then end=compact-550x1200-sw412-dpi210; fi
        echo "INSTRUMENTATION_STATUS: stage=exploration-viewport-end-$end"
      fi
      if [[ $CASE == wrongMarker ]]; then echo NOT_A_PASS
      elif [[ "$*" == *"scenario heldBuildTouch "* ]]; then echo HELD_BUILD_TOUCH_SMOKE_PASS
      elif [[ "$*" == *"scenario miningStatusA11y "* ]]; then echo MINING_STATUS_A11Y_SMOKE_PASS
      else echo FOCUSED_TRAILMARK_NATIVE_SMOKE_PASS; fi
      if [[ $CASE == wrongCode ]]; then echo 'INSTRUMENTATION_CODE: 0'
      else echo 'INSTRUMENTATION_CODE: -1'; fi ;;
  'logcat -d -t 1000') echo 'Synthetic log only' ;;
  *) exit 98 ;;
esac
'''

def check(case, scenario, expected, installs=False, geometry="observed"):
    with tempfile.TemporaryDirectory(prefix="vesper-exploration-fixture-") as temporary:
        root = Path(temporary)
        fake = root / "adb"
        fake.write_text(FAKE)
        fake.chmod(0o700)
        log = root / "called"
        artifacts = root / "artifacts"
        artifacts.mkdir()
        hashes = []
        for name in ("Vesperwake-debug.apk", "Vesperwake-instrumentation.apk"):
            payload = ("TEST BYTES, NOT APK: " + name).encode()
            (artifacts / name).write_bytes(payload)
            hashes.append(f"{hashlib.sha256(payload).hexdigest()}  {name}")
        if case == "wrongHash":
            (artifacts / "Vesperwake-debug.apk").write_bytes(b"modified fixture")
        (artifacts / "SHA256SUMS.txt").write_text("\n".join(hashes) + "\n")
        out = root / "evidence"
        if case == "existingEvidence":
            out.mkdir()
        env = {**os.environ, "PATH": str(root) + ":" + os.environ["PATH"], "FAKE_LOG": str(log),
               "CASE": case, "ANDROID_SERIAL": "emulator-5554",
               "VESPER_EXPLORATION_GEOMETRY": geometry,
               "VESPER_EXPLORATION_DISPOSABLE_EMULATOR": "0" if case == "noConsent" else "1"}
        result = subprocess.run([str(RUNNER), scenario, str(artifacts), str(out)], env=env,
                                capture_output=True, text=True, timeout=8)
        calls = log.read_text().splitlines() if log.exists() else []
        assert (result.returncode == 0) == expected, (case, result.stderr, calls)
        assert any(call.startswith("install ") for call in calls) == installs, (case, calls)
        assert not any(" clear " in call or "uninstall" in call or "install -r" in call for call in calls)
        if expected:
            assert (out / "instrumentation.txt").is_file()
        if case in ("noConsent", "unknown", "invalidGeometry"):
            assert not calls

def main():
    check("ok", "heldBuildTouch", True, True)
    check("ok", "focusedTrailmark", True, True)
    check("ok", "miningStatusA11y", True, True)
    check("nonqemu", "heldBuildTouch", False)
    check("installed", "heldBuildTouch", False)
    check("wrongHash", "heldBuildTouch", False)
    check("existingEvidence", "focusedTrailmark", False)
    check("wrongMarker", "heldBuildTouch", False, True)
    check("wrongCode", "focusedTrailmark", False, True)
    check("installDenied", "heldBuildTouch", False, True)
    check("unknown", "unlisted", False)
    check("noConsent", "heldBuildTouch", False)
    check("wide", "heldBuildTouch", True, True, "wide")
    check("wide", "heldBuildTouch", False, True, "compact")
    check("missingGeometry", "heldBuildTouch", False, True)
    check("changedGeometry", "heldBuildTouch", False, True)
    check("fakeAspect", "focusedTrailmark", False, True)
    check("reversedGeometry", "heldBuildTouch", False, True)
    check("invalidGeometry", "heldBuildTouch", False, geometry="halfOpen")
    print("EXPLORATION_RUNNER_TEST_PASS: 19 fake-ADB checks, zero devices or real installations")

if __name__ == "__main__":
    main()
