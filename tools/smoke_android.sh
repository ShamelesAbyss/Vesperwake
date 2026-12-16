#!/usr/bin/env bash
set -euo pipefail
pkg=com.shamelessabyss.vesperwake
(cd evidence; sha256sum --strict -c SHA256SUMS.txt)
adb install -r evidence/Vesperwake-debug.apk
adb shell am start -W -n "$pkg/.MainActivity"
adb shell uiautomator dump /sdcard/vesperwake-ui.xml >/dev/null
adb pull /sdcard/vesperwake-ui.xml evidence/ui.xml >/dev/null
python3 - <<'PY'
import re,subprocess,xml.etree.ElementTree as ET
nodes=list(ET.parse('evidence/ui.xml').iter('node'))
for label in ('Left','Right','Jump','Mine','Build'):
    assert any(n.get('text')==label for n in nodes), label
right=next(n for n in nodes if n.get('text')=='Right')
x0,y0,x1,y1=map(int,re.findall(r'\d+',right.get('bounds','')))
x,y=str((x0+x1)//2),str((y0+y1)//2)
subprocess.run(['adb','shell','input','swipe',x,y,x,y,'1100'],check=True)
PY
adb exec-out screencap -p > evidence/gameplay.png
test -s evidence/gameplay.png
adb shell input keyevent KEYCODE_HOME
for _ in {1..12}; do
  if adb shell run-as "$pkg" test -s files/vesperwake-world-v1.bin; then break; fi
  sleep 1
done
adb shell run-as "$pkg" test -s files/vesperwake-world-v1.bin
adb shell am force-stop "$pkg"
adb shell am start -W -n "$pkg/.MainActivity"
adb shell pidof "$pkg" | grep -Eq '[0-9]'
