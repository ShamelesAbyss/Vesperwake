#!/usr/bin/env python3
"""Entirely mocked ADB positive/negative safety regression; does not run an emulator."""
import json, os, shutil, struct, subprocess, sys, tempfile, zlib
from pathlib import Path

SCRIPTS = ("smoke_slots.sh", "smoke_genesis_preview.sh", "smoke_optional_input.sh")
ADB = r'''#!/usr/bin/env python3
import json, os, pathlib, sys
args=sys.argv[1:]
with open(os.environ["MOCK_LOG"],"a") as f:
    f.write(json.dumps([os.environ.get("ANDROID_SERIAL"),args])+"\n")
mode=os.environ.get("MOCK_MODE","ok")
actual=os.environ["MOCK_SERIAL"]
if args==["-e","get-serialno"]:
    if mode in ("ambiguous","disconnected"): sys.exit(1)
    print(("physical-usb" if mode=="physical" else actual)+"\r")
    sys.exit(0)
if len(args)>=2 and args[0]=="-s":
    observed=args[1]
    command=args[2:]
else:
    observed=os.environ.get("ANDROID_SERIAL")
    command=args
if command==["get-serialno"]:
    if mode=="disconnected": sys.exit(1)
    print("emulator-5888" if mode=="mismatch" else observed)
    sys.exit(0)
if len(command)==3 and command[:2]==["shell","getprop"]:
    assert observed==actual and command[2] in ("ro.kernel.qemu","ro.boot.qemu")
    if mode=="kernel_fallback": print("1" if command[2]=="ro.boot.qemu" else "0")
    elif mode=="not_qemu": print("0" if command[2]=="ro.kernel.qemu" else "")
    else: print("1" if command[2]=="ro.kernel.qemu" else "")
    sys.exit(0)
assert mode in ("ok","kernel_fallback") and observed==actual,(mode,observed,command)
if command[:4]==["shell","am","instrument","-w"]:
    scenario=command[command.index("scenario")+1] if "scenario" in command else "standard"
    print({"standard":"GENESIS_SMOKE_PASS","slots":"WORLD_SLOTS_SMOKE_PASS",
           "optionalInput":"OPTIONAL_INPUT_SMOKE_PASS","toolbar":"TOOLBAR_CROSSING_PASS",
           "modalClock":"MODAL_CLOCK_SMOKE_PASS"}[scenario])
    print("INSTRUMENTATION_CODE: -1")
elif command[:3]==["shell","pm","clear"]: print("Success")
elif command[:3]==["shell","pm","path"]: print("package:/mock-test.apk")
elif command[:2]==["shell","pidof"]: print(42)
elif command and command[0]=="exec-out":
    payload="mock.png" if command[-1].endswith(".png") else "mock.bin"
    sys.stdout.buffer.write(pathlib.Path(payload).read_bytes())
'''

def chunk(k, data):
    return struct.pack(">I",len(data))+k+data+struct.pack(">I",zlib.crc32(k+data))

def prepare(root, source):
    tools=root/"tools"; tools.mkdir()
    for path in (*SCRIPTS, "smoke_emulator_target.sh", "smoke_android.sh"):
        shutil.copyfile(source/path,tools/path)
    mocks=root/"mocks";mocks.mkdir()
    for name,code in {"adb":ADB,"sleep":"#!/bin/sh\nexit 0\n"}.items():
        path=mocks/name;path.write_text(code);path.chmod(0o755)
    w=h=80
    pixels=b"".join(b"\0"+bytes((x+y*13)%251 for x in range(w*3)) for y in range(h))
    png=b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",w,h,8,2,0,0,0))+chunk(b"IDAT",zlib.compress(pixels,0))+chunk(b"IEND",b"")
    (root/"mock.png").write_bytes(png)
    state=struct.pack(">II",0x56535052,3)+bytes(53)+struct.pack(">qB",42,0)
    (root/"mock.bin").write_bytes(state+struct.pack(">I",zlib.crc32(state)))
    e=root/"evidence"; e.mkdir()
    for prefix in ("Standard","Vesperwake"):
        for label in ("debug","instrumentation"):
            (e/f"{prefix}-{label}.apk").write_bytes(f"{prefix}-{label}".encode())
    def sums(prefix):
        import hashlib
        return "".join(f"{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.name}\n" for p in sorted(e.glob(prefix+"-*.apk")))
    (e/"SHA256SUMS.standard.txt").write_text(sums("Standard"))
    (e/"SHA256SUMS.txt").write_text(sums("Vesperwake"))
    return mocks

def invoke(source,script,mode="ok",inherited=None,serial="emulator-5580",pkg=None):
    with tempfile.TemporaryDirectory(prefix="vesper-mock-serial-") as td:
        root=Path(td); mocks=prepare(root,source); log=root/"adb.jsonl"
        env=dict(os.environ);env.pop("ANDROID_SERIAL",None)
        if inherited is not None:env["ANDROID_SERIAL"]=inherited
        env.update(PATH=str(mocks)+os.pathsep+env["PATH"],MOCK_LOG=str(log),MOCK_MODE=mode,MOCK_SERIAL=serial,
                   VESPER_TEST_PACKAGE=pkg or "com.shamelessabyss.vesperwake.preview.genesis",
                   VESPER_TEST_GEOMETRY="compact")
        result=subprocess.run(["bash",str(root/"tools"/script)],cwd=root,env=env,capture_output=True,text=True,timeout=15)
        trace=[json.loads(x) for x in log.read_text().splitlines()] if log.exists() else []
        return result,trace

def read_only_probe(command):
    return (command==["-e","get-serialno"] or
            len(command)==3 and command[0]=="-s" and command[2]=="get-serialno" or
            len(command)==5 and command[0]=="-s" and command[2:4]==["shell","getprop"] and
            command[4] in ("ro.kernel.qemu","ro.boot.qemu"))

def main(source):
    total=0
    for script in SCRIPTS:
        for inherited,serial in [(None,"emulator-5580"),("emulator-5582","emulator-5582")]:
            result,trace=invoke(source,script,inherited=inherited,serial=serial)
            assert result.returncode==0,(script,result.stdout,result.stderr,trace)
            writes=[(parent,command) for parent,command in trace if not read_only_probe(command)]
            clear=[entry for entry in writes if "clear" in entry[1]]
            assert len(clear)==({"smoke_slots.sh":1,"smoke_optional_input.sh":3,"smoke_genesis_preview.sh":4}[script]),clear
            assert all(command[:2]==["-s",serial] for _,command in clear),clear
            assert all(parent==serial and (command[0]!="-s" or command[1]==serial) for parent,command in writes),writes
            if inherited is not None: assert all(command[:1]!=["-e"] for _,command in trace),trace
            total+=1
        for mode,inherited in [("physical",None),("ambiguous",None),("ok","physical-inherited"),("mismatch","emulator-5544"),("disconnected","emulator-5544")]:
            result,trace=invoke(source,script,mode=mode,inherited=inherited)
            assert result.returncode!=0,(script,result.stdout,trace)
            assert all(read_only_probe(command) for _,command in trace),(script,mode,trace)
            total+=1
        for mode,allowed in [("kernel_fallback",True),("not_qemu",False)]:
            serial="emulator-5580"
            result,trace=invoke(source,script,mode=mode,inherited=serial)
            assert (result.returncode==0)==allowed,(script,mode,result.stdout,result.stderr,trace)
            properties=[(i,command) for i,(_,command) in enumerate(trace) if "getprop" in command]
            assert properties[:2]==[(1,["-s",serial,"shell","getprop","ro.kernel.qemu"]),
                                     (2,["-s",serial,"shell","getprop","ro.boot.qemu"])],(script,trace)
            if allowed:
                mutations=[i for i,(_,command) in enumerate(trace) if not read_only_probe(command)]
                assert mutations and min(mutations)>properties[1][0],trace
                assert all(command[:2]==["-s",serial] for _,command in trace if "clear" in command),trace
            else: assert all(read_only_probe(command) for _,command in trace),(script,trace)
            total+=1
        result,trace=invoke(source,script,pkg="com.other.package")
        assert result.returncode!=0 and not trace,(script,trace)
        total+=1
    print(f"EMULATOR_TARGET_MOCK_PASS: {total} cases (9 allowed, 21 fail closed), no actual device contacted")
if __name__=="__main__":
    main(Path(sys.argv[1]) if len(sys.argv)>1 else Path(__file__).parent/"tools")
