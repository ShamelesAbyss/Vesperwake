#!/usr/bin/env bash
set -euo pipefail
pkg=com.shamelessabyss.vesperwake
(cd evidence; sha256sum --strict -c SHA256SUMS.txt)
adb install -r evidence/Vesperwake-debug.apk
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell am start -W -n "$pkg/.MainActivity"

# The emulator can report an Activity launch before the window exposes its
# first accessible layout. Require the real controls, with a bounded wait.
collect_ui() {
  local destination="$1"; shift
  local n
  for n in {1..10}; do
    adb shell rm -f /sdcard/vesperwake-ui.xml >/dev/null
    timeout 9s adb shell uiautomator dump /sdcard/vesperwake-ui.xml >/dev/null 2>&1 || true
    adb exec-out cat /sdcard/vesperwake-ui.xml > "$destination" 2>/dev/null || true
    if python3 - "$destination" "$@" <<'PY'
import sys,xml.etree.ElementTree as ET
try:
    nodes=list(ET.parse(sys.argv[1]).iter('node'))
    texts=[n.get('text','') for n in nodes]
    if not all(any(label in s for s in texts) for label in sys.argv[2:]): sys.exit(1)
except (OSError,ET.ParseError):
    sys.exit(1)
PY
    then return 0; fi
    sleep 2
  done
  adb shell dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' || true
  adb logcat -d -s AndroidRuntime:W | tail -70 || true
  echo "No matching UI elements after bounded polling: $*" >&2
  return 1
}
collect_ui evidence/ui.xml Left Right Jump Mine Build Craft Info Sound
python3 - <<'PY'
import re,subprocess,xml.etree.ElementTree as ET
nodes=list(ET.parse('evidence/ui.xml').iter('node'))
def pos(label):
    n=next(n for n in nodes if n.get('text')==label)
    x0,y0,x1,y1=map(int,re.findall(r'\d+',n.get('bounds','')))
    return str((x0+x1)//2),str((y0+y1)//2)
x,y=pos('Right')
subprocess.run(['adb','shell','input','swipe',x,y,x,y,'1100'],check=True)
x,y=pos('Craft')
subprocess.run(['adb','shell','input','tap',x,y],check=True)
PY
collect_ui evidence/craft.xml "Press stone" "Kindle lumen"
adb shell input keyevent KEYCODE_BACK
collect_ui evidence/after-craft.xml Left Right Jump Mine Build Craft Info Sound
python3 - <<'PYINNER'
import re,subprocess,xml.etree.ElementTree as ET
n=next(n for n in ET.parse('evidence/after-craft.xml').iter('node') if n.get('text')=='Info')
x0,y0,x1,y1=map(int,re.findall(r'\d+',n.get('bounds','')))
subprocess.run(['adb','shell','input','tap',str((x0+x1)//2),str((y0+y1)//2)],check=True)
PYINNER
collect_ui evidence/info.xml "Field diagnostics" "Android Canvas"
adb shell input keyevent KEYCODE_BACK
collect_ui evidence/pre-capture.xml Left Right Jump Mine Build Craft Info Sound
adb exec-out screencap -p > evidence/gameplay.png
python3 - <<'PY'
from pathlib import Path
p=Path('evidence/gameplay.png')
assert p.stat().st_size > 10000 and p.open('rb').read(8)==b'\x89PNG\r\n\x1a\n'
PY
adb shell input keyevent KEYCODE_HOME
for _ in {1..12}; do
  if adb shell run-as "$pkg" test -s files/vesperwake-world-v1.bin; then break; fi
  sleep 1
done
adb shell run-as "$pkg" test -s files/vesperwake-world-v1.bin
adb exec-out run-as "$pkg" cat files/vesperwake-world-v1.bin > evidence/saved.bin
# Check the installed project actually writes its declared v2 clock and intact CRC.
python3 - <<'PY'
from pathlib import Path
import struct,zlib
b=Path('evidence/saved.bin').read_bytes()
assert len(b)>=73 and struct.unpack_from('>II',b)==(0x56535052,2)
assert struct.unpack_from('>qI',b,len(b)-12)==(struct.unpack_from('>q',b,len(b)-12)[0],zlib.crc32(b[:-4]))
assert struct.unpack_from('>q',b,len(b)-12)[0]>0
PY
adb shell am force-stop "$pkg"
adb shell am start -W -n "$pkg/.MainActivity"
collect_ui evidence/reopen.xml Left Right Jump Mine Build Craft
