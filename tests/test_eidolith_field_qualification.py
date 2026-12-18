#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch
import xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/"tools"))
import qualify_eidolith_field_apk as field

class ApkGuards(unittest.TestCase):
    def test_isolated_package_and_production_exclusion(self):
        app=Path("field.apk")
        test=Path("instrument.apk")
        a=ET.Element("manifest",{"package":field.FIELD,field.NS+"versionName":"0.2.0-eidolith-field.dev"})
        ET.SubElement(a,"application",{field.NS+"debuggable":"true"})
        t=ET.Element("manifest",{"package":field.FIELD+".test"})
        e=ET.SubElement(t,"instrumentation",{field.NS+"targetPackage":field.FIELD,field.NS+"name":field.RUNNER})
        wsi=b''.join(field.FIELD_PREFIX+m+b"\0" for m in field.METHODS)
        path="lib/arm64-v8a/libvesper_wsi.so"
        def invoke(lib,signers=("same","same"),extra=()):
            with patch.object(field,"manifest",side_effect=[a,t]), patch.object(field,"digest",return_value="hash"), \
                patch.object(field,"members",side_effect=[[(path,lib),("lib/arm64-v8a/libvesper_eidolith_lab.so",b"native"),*extra], [("classes.dex",field.PROOF)]]), \
                patch.object(field,"debug_signer",side_effect=signers):
                return field.enabled(None,None,"arm64-v8a",app,test)
        self.assertEqual(invoke(wsi)["test_package"],field.FIELD+".test")
        with self.assertRaisesRegex(ValueError,"exact Field JNI"): invoke(wsi.replace(b"nativeOpen\0",b"nativeOpenTerrain\0"))
        with self.assertRaisesRegex(ValueError,"Standalone AHB"): invoke(wsi+b"EidolithAhbBridge_nativeBegin\0")
        with self.assertRaisesRegex(ValueError,"certificates"): invoke(wsi,("one","other"))
        with self.assertRaisesRegex(ValueError,"ABI"): invoke(wsi,extra=[("lib/x86_64/rogue.so",b"")])
        e.set(field.NS+"targetPackage",field.PREFIX)
        with self.assertRaisesRegex(ValueError,"runner"): invoke(wsi)
        with patch.object(field,"disabled"), patch.object(field,"members",return_value=[("classes.dex",field.FIELD_CLASS)]), \
             self.assertRaisesRegex(ValueError,"Field provider"):
            field.exclusion(None,app,field.PREFIX)

FAKE='''#!/usr/bin/env bash
set -eu
[[ "$1" == -s && "$2" == emulator-5556 ]]; shift 2
printf '%s\\n' "$*" >> calls.log
case "$*" in
  "get-serialno") echo emulator-5556 ;;
  "shell getprop ro.kernel.qemu"|"shell getprop ro.boot.qemu") [[ "$MODE" == nonqemu ]] && echo 0 || echo 1 ;;
  "shell pm list packages -u --user 0")
     echo package:android
     if [[ "$MODE" == existing ]]; then echo package:com.shamelessabyss.vesperwake.preview.eidolith.test; fi
     ;;
  install*) echo Success ;;
  "shell am instrument "*)
     pass='EIDOLITH_LIVE_NATIVE_FIELD_TERRAIN_PASS: seed=8; visibleGpuDraws=12; zero-GPU warm Canvas fallback hits=4'
     case "$MODE" in
       success) echo "$pass"; echo 'INSTRUMENTATION_CODE: -1' ;;
       duplicate) echo "$pass"; echo "$pass"; echo 'INSTRUMENTATION_CODE: -1' ;;
       no_draw) echo "${pass/visibleGpuDraws=12/visibleGpuDraws=0}"; echo 'INSTRUMENTATION_CODE: -1' ;;
       no_fallback) echo "${pass/fallback hits=4/fallback hits=0}"; echo 'INSTRUMENTATION_CODE: -1' ;;
       no_return_code) echo "$pass" ;;
       wrong_exit) echo "$pass"; echo 'INSTRUMENTATION_CODE: 0' ;;
       unsupported) echo 'EIDOLITH_FIELD_NATIVE_FAIL: unavailable'; echo 'INSTRUMENTATION_CODE: 0' ;;
       *) exit 4 ;;
     esac
     ;;
  *) exit 4 ;;
esac
'''

class RuntimeShellGuards(unittest.TestCase):
    def test_ten_disposable_paths(self):
        for mode,code,installs in [("success",0,2),("duplicate",1,2),("no_draw",1,2),
            ("no_fallback",1,2),("no_return_code",1,2),("wrong_exit",1,2),
            ("unsupported",1,2),("existing",2,0),("nonqemu",2,0),("tampered",1,0)]:
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as scratch:
                d=Path(scratch)
                (d/"tools").mkdir(); (d/"bin").mkdir(); (d/"evidence"/"field-apks").mkdir(parents=True)
                for name in ("smoke_emulator_target.sh","smoke_eidolith_field_native.sh"):
                    shutil.copyfile(ROOT/"tools"/name,d/"tools"/name)
                fake=d/"bin"/"adb";fake.write_text(FAKE);fake.chmod(0o755)
                bundle=d/"evidence"/"field-apks"
                names=("Vesperwake-Eidol-Field-x86_64-debug.apk","Vesperwake-Eidol-Field-x86_64-test.apk")
                with (bundle/"SHA256SUMS.txt").open("w") as sha:
                    for n in names:
                        blob=n.encode()
                        (bundle/n).write_bytes(blob)
                        sha.write(f"{hashlib.sha256(blob).hexdigest()}  {n}\n")
                if mode=="tampered": (bundle/names[0]).write_text("fake")
                env={**os.environ,"PATH":str(d/"bin")+":"+os.environ["PATH"],"MODE":mode,
                     "ANDROID_SERIAL":"emulator-5556","VESPER_DISPOSABLE_EMULATOR":"1","GITHUB_ACTIONS":"true"}
                result=subprocess.run(["bash","tools/smoke_eidolith_field_native.sh"],cwd=d,env=env,
                                      capture_output=True,text=True,timeout=5)
                self.assertEqual(result.returncode,code,(result.stdout,result.stderr))
                calls=(d/"calls.log").read_text().splitlines()
                self.assertEqual(sum(x.startswith("install ") for x in calls),installs)
                if mode=="success":
                    self.assertIn("status=PASS",(d/"evidence"/"field-runtime-result.txt").read_text())
