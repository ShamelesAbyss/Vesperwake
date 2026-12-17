#!/usr/bin/env python3
import hashlib, json, os, pathlib, subprocess, tempfile

HERE=pathlib.Path(__file__).resolve().parent
MOCK=r'''#!/usr/bin/env python3
import sys,json,os
args=sys.argv[1:]
mode=os.environ["MODE"]
with open(os.environ["LOG"],"a") as f: print(json.dumps(args),file=f)
if args==["-e","get-serialno"]:
 print("emulator-5554");sys.exit()
assert args[:2]==["-s","emulator-5554"],args
a=args[2:]
if a==["get-serialno"]: print("emulator-5666" if mode=="mismatch" else "emulator-5554")
elif a[:2]==["shell","getprop"]:
 print("1" if mode!="not-qemu" and (mode!="fallback" or a[2]=="ro.boot.qemu") else "0")
elif a[:5]==["shell","pm","list","packages","-u"]:
 if mode=="occupied": print("package:com.shamelessabyss.vesperwake.test\r")
 if mode=="list-failed": sys.exit(1)
elif a[0]=="install":
 if mode=="install-failed": sys.exit(1)
elif a[:3]==["shell","am","instrument"]:
 assert a[3:]==["-w","-r","-e","scenario","keyLease","-e","geometry","compact",
      "com.shamelessabyss.vesperwake.test/com.shamelessabyss.vesperwake.GenesisSmoke"],a
 print("KEY_LEASE_SMOKE_PASS\r" if mode!="no-marker" else "Earlier KEY_LEASE_SMOKE_PASS")
 print(("INSTRUMENTATION_CODE: 0" if mode=="bad-result" else "INSTRUMENTATION_CODE: -1")+"\r")
 if mode=="transport-fail": sys.exit(1)
elif a in (["shell","input","keyevent","KEYCODE_WAKEUP"],["shell","wm","dismiss-keyguard"],
 ["shell","am","start","-W","-a","android.settings.SETTINGS"],["logcat","-d","-t","1000"]): pass
else: raise AssertionError(a)
'''
modes=("ok","fallback","opt-out","physical","not-qemu","mismatch","tampered",
       "duplicate","occupied","list-failed","stale-output","install-failed","no-marker",
       "bad-result","transport-fail")
for mode in modes:
 with tempfile.TemporaryDirectory() as t:
  d=pathlib.Path(t); adb=d/"adb"; adb.write_text(MOCK); adb.chmod(0o700)
  names=("Vesperwake-debug.apk","Vesperwake-instrumentation.apk")
  manifest=[]
  for name in names:
   payload=name.encode()
   manifest.append(hashlib.sha256(payload).hexdigest()+"  "+name+"\n")
   (d/name).write_bytes(payload if mode!="tampered" else b"bad")
  (d/"SHA256SUMS.txt").write_text("".join(manifest)+(manifest[0] if mode=="duplicate" else ""))
  out=d/"result"; log=d/"log"
  if mode=="stale-output": out.mkdir()
  env=dict(os.environ,PATH=str(d)+":"+os.environ["PATH"],MODE=mode,LOG=str(log))
  env.pop("ANDROID_SERIAL",None)
  if mode!="opt-out": env["VESPER_KEY_LEASE_DISPOSABLE_EMULATOR"]="1"
  if mode=="physical": env["ANDROID_SERIAL"]="physical-usb"
  p=subprocess.run(["bash",str(HERE/"smoke_key_lease.sh"),str(d),str(out)],
      env=env,capture_output=True,text=True,timeout=10)
  assert (p.returncode==0)==(mode in ("ok","fallback")),(mode,p)
  calls=[json.loads(line) for line in log.read_text().splitlines()] if log.exists() else []
  assert not any("clear" in a or "uninstall" in a or "reset" in a for a in calls)
  safe=any(a[2:3]==["install"] for a in calls)
  assert safe==(mode in ("ok","fallback","install-failed","no-marker","bad-result","transport-fail")),(mode,calls)
  if mode in ("opt-out","physical"): assert not calls,(mode,calls)
  if mode in ("no-marker","bad-result","transport-fail"): assert (out/"logcat.txt").is_file()
print("KEY_LEASE_HOST_SMOKE_MOCK_PASS: 15 cases; no ADB device used")
