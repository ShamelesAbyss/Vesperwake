import struct
from pathlib import Path
import tempfile
import zlib

from verify_android_capture_png import MAX_CHUNKS, SIGNATURE, verify

def ch(tag,data):
    return struct.pack(">I",len(data))+tag+data+struct.pack(">I",zlib.crc32(tag+data))

def png(w=2,h=2,raw=b"\x00"+b"\x90"*8+b"\x00"+b"\x13"*8,broken=b""):
    return SIGNATURE+ch(b"IHDR",struct.pack(">IIBBBBB",w,h,8,6,0,0,0))+\
        ch(b"IDAT",broken or zlib.compress(raw))+ch(b"IEND",b"")

with tempfile.TemporaryDirectory(prefix="vesper-png-oracle-") as d:
    f=Path(d)/"test.png"
    good=png()
    f.write_bytes(good)
    assert verify(f)==(2,2)
    bad=(good[:33],good[:-1],good+b"junk",png(w=9000),png(raw=b"\x05"+b"\x00"*17),
         png(raw=b"\x00"*100),png(broken=b"random"),png(raw=b"\x00"*17),
         good[:50]+bytes([good[50]^1])+good[51:],
         good[:33]+ch(b"tEXt",b"k\x00v")*MAX_CHUNKS+good[33:],
         good[:33]+ch(b"PLTE",b"\x00\x00")+good[33:],
         good[:-12]+ch(b"PLTE",b"\x00"*3)+good[-12:])
    for payload in bad:
        f.write_bytes(payload)
        try:
            verify(f)
        except (ValueError,zlib.error):
            continue
        raise AssertionError("invalid PNG accepted")
print(f"ANDROID_CAPTURE_PNG_HOST_PASS: 1 accepted, {len(bad)} rejected")
