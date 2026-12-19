# SPDX-License-Identifier: Apache-2.0
"""Host readback. Run with ANGLE directory, fixture directory, CPU executable, SPV."""
import contextlib
import struct
import subprocess
import sys
from pathlib import Path

from PIL import Image
import expedition_vulkan

if not __debug__:
    raise RuntimeError("Assertions required")
folder, exe, spv = map(Path, sys.argv[2:])
assets = Path("app/src/main/assets/prisma")
bank = b"".join(Image.open(assets / (name+"_atlas.png")).convert("RGBA").tobytes()
                for name in ("terrain", "surveyor"))
(folder/"assets.bin").write_bytes(bank)
paths = [p.with_suffix("") for p in sorted(folder.glob("*.ews"),key=lambda f:f.stem)]
assert len(paths)==27, len(paths)
subprocess.run([exe, folder/"assets.bin", *paths], check=True)
vk, angle, frames = [], [], {}
offset = 512*468*4
for path in paths:
    row = path.with_suffix(".row").read_bytes()
    revision=struct.unpack_from("<Q",path.with_suffix(".ews").read_bytes(),32)[0]
    assert revision==len(frames)+1
    frames[path.stem]=struct.unpack("<512i",row)
    w,h = struct.unpack_from("<II", row, 56)
    expected = path.with_suffix(".rgba").read_bytes()
    upload = (row+bank).ljust(offset,b"\0")
    def save(data, path=path, size=(w,h)):
        Image.frombytes("RGBA",size,data).save(path.with_suffix(".angle.png"))
    def capture(data, path=path, size=(w,h)):
        Image.frombytes("RGBA",size,data[offset:]).save(path.with_suffix(".vk.png"))
    pad = bytes(192*128*4)
    vk.append((upload+pad, upload+expected+pad[len(expected):], capture))
    angle.append((upload,w,h,expected,save))

# Independent expectations at the seam between chunks -1 and 0.
before, opened, restored = [frames[k] for k in ("00-surface","02-open","03-restored")]
def cell(frame,x,y):
    return frame[32+(y-frame[5])*25+x-frame[4]]
def mask(frame,x):
    return ((cell(frame,x,10)>>24)&255)//3%16

assert [r[10] for r in (before,opened,restored)] == [0,1,0]
assert [cell(r,0,10)&255 for r in (before,opened,restored)] == [1,0,1]
assert [mask(r,-1) for r in (before,opened,restored)] == [14,12,14]
assert [mask(r,1) for r in (before,opened,restored)] == [14,6,14]
assert before[32:]==restored[32:]
assert frames["04-zoom"][14:16]==(160,112)
for r in frames.values():
    if r[21]:
        assert (r[19]-r[2])%r[1]==r[1]//2 and (r[20]-r[3])%r[1]==r[1]//2
assert frames["10-aim"][7]&4
assert cell(frames["10-aim"],9,20)&255==0
assert cell(frames["11-light"],9,20)&255==4
assert frames["11-light"][13]==frames["10-aim"][13]-1
assert frames["12-equipped"][7]&2
with contextlib.ExitStack() as resources:
    expedition_vulkan.dispatch(resources,spv.read_bytes(),vk)
import expedition_angle
expedition_angle.dispatch(angle)

for backend in ("vk","angle"):
    def grab(name):
        return Image.open(folder/(name+"."+backend+".png")).convert("RGB")
    a,b,c=map(grab,("00-surface","02-open","03-restored"))
    assert a.tobytes()==c.tobytes()
    # Exclude brackets and actor. Compare the actual target interior on the
    # first readback after mining, and an unchanged strip on the far side.
    assert a.crop((94,72,98,76)).tobytes()!=b.crop((94,72,98,76)).tobytes()
    assert a.crop((0,70,72,90)).tobytes()==b.crop((0,70,72,90)).tobytes()
    assert a.crop((30,4,45,9)).tobytes()!=b.crop((30,4,45,9)).tobytes()
    assert grab("10-aim").crop((110,45,116,56)).tobytes()!=grab("11-light").crop((110,45,116,56)).tobytes()
    assert grab("11-light").crop((96,57,105,70)).tobytes()!=grab("12-equipped").crop((96,57,105,70)).tobytes()
print("EXPEDITION_READBACK_PASS")
