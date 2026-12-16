from pathlib import Path
import os, subprocess, tempfile

script=Path(__file__).with_name('smoke_wsi.sh')
with tempfile.TemporaryDirectory() as d:
    p=Path(d); adb=p/'adb'; trace=p/'trace'
    adb.write_text("""#!/bin/bash
printf '%s\\n' "$*" >> "$TRACE"
case "$*" in
 '-s emulator-5554 get-serialno') echo emulator-5554 ;;
 '-s emulator-5554 shell getprop ro.kernel.qemu') echo "$KERNEL" ;;
 '-s emulator-5554 shell getprop ro.boot.qemu') echo "$BOOT" ;;
 '-s emulator-5554 install -r evidence/WSI-debug.apk') exit 73 ;;
 *) exit 99 ;;
esac
""")
    adb.chmod(0o700)
    for serial,kernel,boot,status,expect in [
        ("physical-device","1","1",2,[]),
        ("emulator-9999","1","1",2,["-s emulator-9999 get-serialno"]),
        ("emulator-5554","0","",2,["-s emulator-5554 get-serialno","-s emulator-5554 shell getprop ro.kernel.qemu","-s emulator-5554 shell getprop ro.boot.qemu"]),
        ("emulator-5554","1","",73,["-s emulator-5554 get-serialno","-s emulator-5554 shell getprop ro.kernel.qemu","-s emulator-5554 install -r evidence/WSI-debug.apk"]),
        ("emulator-5554","0","1",73,["-s emulator-5554 get-serialno","-s emulator-5554 shell getprop ro.kernel.qemu","-s emulator-5554 shell getprop ro.boot.qemu","-s emulator-5554 install -r evidence/WSI-debug.apk"])
    ]:
        trace.write_text("")
        r=subprocess.run(['bash',str(script)],env={**os.environ,"PATH":f"{p}:"+os.environ['PATH'],"TRACE":str(trace),"ANDROID_SERIAL":serial,"KERNEL":kernel,"BOOT":boot},capture_output=True,timeout=3)
        assert r.returncode==status,(serial,kernel,boot,r.returncode,r.stderr)
        assert trace.read_text().splitlines()==expect
print('WSI_PIN_MOCK_PASS 5 scenarios; fake adb, no installs or device mutations')

# These tests go beyond first install, but every command still goes through a fake ADB.
with tempfile.TemporaryDirectory(prefix="vesper-wsi-pipeline-") as root:
    work=Path(root)
    (work/"evidence").mkdir()
    trace=work/"trace"
    adb=work/"adb"
    adb.write_text("""#!/bin/bash
printf '%s\\n' "$*" >> "$TRACE"
[[ $1 == "-s" && $2 == "emulator-5554" ]] || exit 98
shift 2
case "$*" in
 "get-serialno") echo emulator-5554 ;;
 "shell getprop ro.kernel.qemu") echo 1 ;;
 "shell wm density 210") [[ $FAULT == viewport ]] && exit 44 || exit 0 ;;
 "shell am instrument"*) printf '%s\\n' WSI_TEXTURE_PROVEN 'INSTRUMENTATION_CODE: -1' ;;
 "exec-out run-as "*"/wsi-texture.png") printf '\\211PNG\\r\\n\\032\\n' ;;
 "exec-out screencap -p") printf 'diagnostic' ;;
 *) exit 0 ;;
esac
""")
    adb.chmod(0o700)
    (work/"sleep").write_text("#!/bin/sh\nexit 0\n")
    (work/"sleep").chmod(0o700)
    for mode,reason in [("viewport",44),("short_png",1)]:
        trace.write_text("")
        env={**os.environ,"PATH":f"{work}:"+os.environ["PATH"],"TRACE":str(trace),
             "ANDROID_SERIAL":"emulator-5554","FAULT":mode}
        result=subprocess.run(["bash",str(script.resolve())],cwd=work,env=env,capture_output=True,timeout=8)
        assert result.returncode==reason,(mode,result.returncode,result.stdout,result.stderr)
        calls=trace.read_text().splitlines()
        assert all(call.startswith("-s emulator-5554 ") for call in calls)
        assert calls[-2:]==["-s emulator-5554 shell wm size reset","-s emulator-5554 shell wm density reset"]
        assert not (work/"evidence/wsi-texture.png").exists()
        assert not list((work/"evidence").glob(".wsi-texture.*"))
        if mode=="viewport":
            assert not any("am instrument" in call for call in calls)
        else:
            assert b"Android capture rejected" in result.stderr
print("WSI_VIEWPORT_AND_PNG_MOCK_PASS viewport rollback and truncated texture rejection")
