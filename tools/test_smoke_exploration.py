#!/usr/bin/env python3
"""Credential-free fake-ADB checks; does not run Android or install any APK."""
import hashlib
import json
import zipfile
import os
from pathlib import Path
import subprocess
import tempfile

RUNNER = Path(__file__).with_name("smoke_exploration.sh")
DETACHED = {
    "rainfrontCanvas", "trailCampCanvas", "portableDocumentContract", "fieldControlsDetached",
    "campFootprintCanvas", "controlsVisibilityPreset", "surveySealPanel",
    "fieldActorsCanvas", "surveyorStrideCanvas", "mosskipperCanvas",
}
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
      fixture=no
      case "$*" in
        *"scenario rainfrontCanvas "*|*"scenario trailCampCanvas "*|*"scenario portableDocumentContract "*|*"scenario fieldControlsDetached "*|\
        *"scenario campFootprintCanvas "*|*"scenario controlsVisibilityPreset "*|*"scenario surveySealPanel "*|\
        *"scenario fieldActorsCanvas "*|*"scenario surveyorStrideCanvas "*|*"scenario mosskipperCanvas "*) fixture=yes ;;
      esac
      if [[ ($fixture == no && $CASE != missingGeometry) || $CASE == fabricatedDetachedGeometry ]]; then
        if [[ $CASE == reversedGeometry ]]; then
          echo "INSTRUMENTATION_STATUS: stage=exploration-viewport-end-$actual"
        fi
        echo "INSTRUMENTATION_STATUS: stage=exploration-viewport-begin-$actual"
        end=$actual
        if [[ $CASE == changedGeometry ]]; then end=compact-550x1200-sw412-dpi210; fi
        echo "INSTRUMENTATION_STATUS: stage=exploration-viewport-end-$end"
      fi
      if [[ $CASE == wrongMarker ]]; then echo NOT_A_PASS
      elif [[ $CASE == foreignMarker ]]; then echo PORTABLE_DOCUMENT_CONTRACT_SMOKE_PASS
      elif [[ "$*" == *"scenario fieldControlsDetached "* ]]; then echo FIELD_CONTROLS_DETACHED_NATIVE_PASS
      elif [[ "$*" == *"scenario heldBuildTouch "* ]]; then echo HELD_BUILD_TOUCH_SMOKE_PASS
      elif [[ "$*" == *"scenario miningStatusA11y "* ]]; then echo MINING_STATUS_A11Y_SMOKE_PASS
      elif [[ "$*" == *"scenario rainfrontCanvas "* ]]; then echo RAINFRONT_NATIVE_CANVAS_PASS
      elif [[ "$*" == *"scenario trailCampCanvas "* ]]; then echo TRAIL_CAMP_NATIVE_CANVAS_PASS
      elif [[ "$*" == *"scenario portableDocumentContract "* ]]; then echo PORTABLE_DOCUMENT_CONTRACT_SMOKE_PASS
      elif [[ "$*" == *"scenario campFootprintCanvas "* ]]; then echo CAMP_FOOTPRINT_NATIVE_CANVAS_PASS
      elif [[ "$*" == *"scenario controlsVisibilityPreset "* ]]; then echo CONTROLS_VISIBILITY_PRESET_NATIVE_PASS
      elif [[ "$*" == *"scenario surveySealPanel "* ]]; then echo SURVEY_SEAL_PANEL_PASS
      elif [[ "$*" == *"scenario fieldActorsCanvas "* ]]; then echo FIELD_ACTORS_CANVAS_PASS
      elif [[ "$*" == *"scenario surveyorStrideCanvas "* ]]; then echo SURVEYOR_STRIDE_CANVAS_PASS
      elif [[ "$*" == *"scenario mosskipperCanvas "* ]]; then echo MOSSKIPPER_CANVAS_PASS
      else echo FOCUSED_TRAILMARK_NATIVE_SMOKE_PASS; fi
      if [[ $CASE == wrongCode ]]; then echo 'INSTRUMENTATION_CODE: 0'
      else echo 'INSTRUMENTATION_CODE: -1'; fi ;;
  'logcat -d -t 1000') echo 'Synthetic log only' ;;
  *) exit 98 ;;
esac
'''

SDK_AAPT = r'''#!/usr/bin/env python3
import os,sys
mode=os.environ['CASE']
test="instrumentation" in sys.argv[3]
pkg='com.shamelessabyss.vesperwake'
if sys.argv[2]=='badging':
    name=(pkg+'.test') if test else pkg
    if test and mode=='wrongTestPackage': name=pkg+'.wsi.test'
    if not test and mode=='wrongGamePackage': name=pkg+'.preview.genesis'
    print("package: name='"+name+"' versionCode='"+("" if test else "1")+
          "' versionName='"+("" if test else "0.1.0-dev")+"'")
    if not (test and mode=='notDebuggable'): print('application-debuggable')
    if test and mode=='testPermission': print("uses-permission: name='android.permission.INTERNET'")
elif test:
    print("    E: instrumentation (line=3)")
    name=pkg+(".WsiSmoke" if mode=='wrongRunner' else ".GenesisSmoke")
    target=pkg+(".wsi" if mode=='wrongTarget' else "")
    print('      A: android:name(0x01010003)="'+name+'"')
    print('      A: android:targetPackage(0x01010021)="'+target+'"')
else:
    print("""  E: manifest (line=2)
    E: application (line=17)
      E: activity (line=26)
        A: android:name(0x01010003)="com.shamelessabyss.vesperwake.MainActivity"
        A: android:exported(0x01010010)=(type 0x12)0xffffffff
        E: intent-filter (line=31)
          E: action (line=32)
            A: android:name(0x01010003)="android.intent.action.MAIN"
          E: category (line=34)
            A: android:name(0x01010003)="android.intent.category.LAUNCHER"
""")
    if mode=='unexpectedService':
        print('      E: service (line=45)')
        print('        A: android:name(0x01010003)="fixture.UnapprovedService"')
'''

SDK_SIGNER = r'''#!/usr/bin/env python3
import os,sys
mode=os.environ['CASE']
test="instrumentation" in sys.argv[-1]
if mode=='badSignature' and test: sys.exit(1)
print('Signer #1 certificate DN: C=US, O=Android, CN='+('Other' if mode=='notDebugSigner' else 'Android Debug'))
print('Signer #1 certificate SHA-256 digest: '+ ('1' if mode=='mismatchedSigner' and test else 'a')*64)
if mode=='multiSigner' and test:
    print('Signer #2 certificate SHA-256 digest: '+'2'*64)
'''

def check(case, scenario, expected, installs=False, geometry="observed"):
    with tempfile.TemporaryDirectory(prefix="vesper-exploration-fixture-") as temporary:
        root = Path(temporary)
        fake = root / "adb"
        fake.write_text(FAKE)
        fake.chmod(0o700)
        tools=root / "sdk-tools"
        tools.mkdir()
        for name, body in (("aapt",SDK_AAPT),("apksigner",SDK_SIGNER)):
            exe=tools / name
            if case!="missingSdk":
                exe.write_text(body)
                exe.chmod(0o700)
        log = root / "called"
        artifacts = root / "artifacts"
        artifacts.mkdir()
        hashes = []
        for name in ("Vesperwake-debug.apk", "Vesperwake-instrumentation.apk"):
            with zipfile.ZipFile(artifacts / name,"w") as apk:
                apk.writestr("AndroidManifest.xml","Synthetic fake-SDK manifest")
                apk.writestr("classes.dex","Synthetic, never a real APK")
            hashes.append(f"{hashlib.sha256((artifacts / name).read_bytes()).hexdigest()}  {name}")
        if case == "wrongHash":
            (artifacts / "Vesperwake-debug.apk").write_bytes(b"modified fixture")
        (artifacts / "SHA256SUMS.txt").write_text("\n".join(hashes) + "\n")
        out = root / "evidence"
        if case == "existingEvidence":
            out.mkdir()
        env = {**os.environ, "PATH": str(root) + ":" + os.environ["PATH"], "FAKE_LOG": str(log),
               "CASE": case, "ANDROID_SERIAL": "emulator-5554",
               "VESPER_EXPLORATION_GEOMETRY": geometry,"VESPER_EXPLORATION_BUILD_TOOLS":str(tools),
               "VESPER_EXPLORATION_DISPOSABLE_EMULATOR": "0" if case == "noConsent" else "1"}
        result = subprocess.run([str(RUNNER), scenario, str(artifacts), str(out)], env=env,
                                capture_output=True, text=True, timeout=8)
        calls = log.read_text().splitlines() if log.exists() else []
        assert (result.returncode == 0) == expected, (case, result.stderr, calls)
        assert any(call.startswith("install ") for call in calls) == installs, (case, calls)
        assert not any(" clear " in call or "uninstall" in call or "install -r" in call for call in calls)
        if expected:
            assert (out / "instrumentation.txt").is_file()
            detached=scenario in DETACHED
            scope=(out / "evidence-scope.txt").read_text().strip()
            assert scope==("detached-native-fixture" if detached else "measured-world-viewport")
            assert ("exploration-viewport-" in (out / "instrumentation.txt").read_text()) != detached
            assert json.loads((out / "apk-pair.json").read_text())["instrumentation"]["runner"].endswith(".GenesisSmoke")
            assert all(str(out / "apk-pair") in call for call in calls if call.startswith("install "))
        if case in ("fabricatedDetachedGeometry", "foreignMarker", "wrongMarker", "wrongCode"):
            assert not (out / "evidence-scope.txt").exists()
        if case in ("noConsent", "unknown", "invalidGeometry", "detachedGeometryAssertion"):
            assert not calls

def main():
    check("ok", "heldBuildTouch", True, True)
    check("ok", "focusedTrailmark", True, True)
    check("ok", "miningStatusA11y", True, True)
    check("ok", "rainfrontCanvas", True, True)
    check("ok", "trailCampCanvas", True, True)
    check("ok", "portableDocumentContract", True, True)
    check("ok", "fieldControlsDetached", True, True)
    for scenario in ("campFootprintCanvas", "controlsVisibilityPreset", "surveySealPanel",
                     "fieldActorsCanvas", "surveyorStrideCanvas", "mosskipperCanvas"):
        check("ok", scenario, True, True)
    for scenario in ("campFootprintCanvas", "controlsVisibilityPreset", "surveySealPanel"):
        check("foreignMarker", scenario, False, True)
        check("fabricatedDetachedGeometry", scenario, False, True)
        check("detachedGeometryAssertion", scenario, False, geometry="wide")
    check("unknown", "campFootprintCanvas-extra", False)
    check("foreignMarker", "fieldControlsDetached", False, True)
    check("fabricatedDetachedGeometry", "fieldControlsDetached", False, True)
    check("detachedGeometryAssertion", "fieldControlsDetached", False, geometry="wide")
    check("detachedGeometryAssertion", "rainfrontCanvas", False, geometry="compact")
    check("fabricatedDetachedGeometry", "trailCampCanvas", False, True)
    check("wrongMarker", "portableDocumentContract", False, True)
    check("wrongCode", "rainfrontCanvas", False, True)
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
    for case in ("wrongTestPackage", "wrongGamePackage", "wrongRunner", "wrongTarget",
                 "notDebuggable", "testPermission", "mismatchedSigner", "badSignature",
                 "multiSigner", "notDebugSigner", "missingSdk", "unexpectedService"):
        check(case, "heldBuildTouch", False)
    print("EXPLORATION_RUNNER_TEST_PASS: 58 fake-ADB checks, zero devices or real installations")

if __name__ == "__main__":
    main()
