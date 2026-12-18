#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
ns=com.shamelessabyss.vesperwake
preview=$ns.preview.genesis
[[ ${GITHUB_ACTIONS:-} == true && ${VESPER_DISPOSABLE_EMULATOR:-} == 1 &&
   ${VESPER_TEST_GEOMETRY:-} == calcite-scene && ${VESPER_TEST_PACKAGE:-} == "$preview" ]]
source tools/smoke_emulator_target.sh
pin_disposable_emulator
a=(timeout --kill-after=3s 12s adb -s "$ANDROID_SERIAL")
b=(adb -s "$ANDROID_SERIAL")
packages=$("${a[@]}" shell pm list packages -u --user 0 | tr -d '\r')
if grep -Fxq "package:$preview" <<< "$packages" || grep -Fxq "package:$preview.test" <<< "$packages"; then
  echo 'Calcite screenshot requires a fresh isolated preview; no package was installed' >&2
  exit 2
fi
(cd evidence; sha256sum --strict -c SHA256SUMS.txt)
timeout --kill-after=5s 60s "${b[@]}" install evidence/Vesperwake-debug.apk | grep -Fx Success
timeout --kill-after=5s 60s "${b[@]}" install -t evidence/Vesperwake-instrumentation.apk | grep -Fx Success
pending=evidence/eidolith-calcite-lanternfen.png.partial
[[ ! -e evidence/eidolith-calcite-lanternfen.png && ! -e "$pending" ]]
restore() {
  local rc=$?
  rm -f -- "$pending" || true
  "${a[@]}" shell am force-stop "$preview" >/dev/null 2>&1 || true
  "${a[@]}" shell wm size reset >/dev/null 2>&1 || true
  "${a[@]}" shell wm density reset >/dev/null 2>&1 || true
  return "$rc"
}
trap restore EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
"${a[@]}" shell wm size 540x1200
"${a[@]}" shell wm density 210
# Start a real background activity instead of allowing launcher-widget focus noise.
"${a[@]}" shell am start -W -a android.settings.SETTINGS >/dev/null
"${a[@]}" shell am force-stop com.android.launcher3
timeout --kill-after=5s 120s "${b[@]}" shell am instrument -w -r -e scenario eidolithCavernCurtainScreenshot "$preview.test/$ns.GenesisSmoke" |
  tr -d '\r' | tee evidence/calcite-scene-proof.txt
grep -Fxq EIDOLITH_CAVERN_CURTAIN_SCREENSHOT_PASS evidence/calcite-scene-proof.txt
grep -Fxq 'INSTRUMENTATION_CODE: -1' evidence/calcite-scene-proof.txt
timeout --kill-after=3s 8s "${b[@]}" exec-out run-as "$preview" cat files/eidolith-calcite-lanternfen.png > "$pending"
python3 -I - "$pending" <<'PYPNG'
import os, struct, sys, zlib
path=sys.argv[1]
assert 1000 < os.stat(path).st_size <= 8*1024*1024
with open(path,'rb') as image:
    data=image.read()
assert data.startswith(b'\x89PNG\r\n\x1a\n')
offset=8
allowed={b"IHDR",b"sRGB",b"sBIT",b"gAMA",b"cHRM",b"IDAT",b"IEND"}
seen=set()
chunks=[]
ended=False
stride=None
while offset < len(data):
    assert offset+12 <= len(data)
    length, kind = struct.unpack_from('>I4s',data,offset)
    end=offset+12+length
    assert end <= len(data) and kind in allowed
    assert kind==b'IDAT' or kind not in seen
    seen.add(kind)
    payload=data[offset+8:end-4]
    assert zlib.crc32(kind+payload)==struct.unpack_from('>I',data,end-4)[0]
    if offset==8:
        assert kind==b'IHDR' and length==13 and struct.unpack_from('>II',payload)==(540,1200)
        bit_depth,color,compression,filter_method,interlace=payload[8:]
        assert bit_depth==8 and color in (2,6) and (compression,filter_method,interlace)==(0,0,0)
        stride=1+540*(3 if color==2 else 4)
    if kind==b'IDAT':
        chunks.append(payload)
    if kind in {b'sRGB',b'sBIT',b'gAMA',b'cHRM'}:
        assert not chunks and length=={b'sRGB':1,b'sBIT':3 if color==2 else 4,b'gAMA':4,b'cHRM':32}[kind]
    if kind==b'IEND':
        assert length==0 and end==len(data)
        ended=True
    offset=end
assert chunks and ended and stride is not None
length=1200*stride
decoder=zlib.decompressobj()
scan=decoder.decompress(b''.join(chunks),length+1)
assert decoder.eof and not decoder.unused_data and not decoder.unconsumed_tail and len(scan)==length
assert all(scan[row] <= 4 for row in range(0,length,stride))
PYPNG
mv -- "$pending" evidence/eidolith-calcite-lanternfen.png
sha256sum evidence/eidolith-calcite-lanternfen.png >> evidence/calcite-scene-proof.txt
