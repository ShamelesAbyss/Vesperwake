# SPDX-License-Identifier: Apache-2.0
"""Prepare an exact immutable Cuttlefish guest ZIP in fresh private scratch, without boot."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import stat
import sys
import zipfile

BYTES=1382687685
MD5="e51d049a3831a4aaf3dff5117fb0cf27"
PINS={
"android-info.txt":(83,0xb3159ad7),
"boot.img":(67108864,0xc09bcf85),
"cuttlefish_example_custom.img":(1048576,0xebbb6460),
"fastboot-info.txt":(252,0x1fa5f537),
"init_boot.img":(8388608,0x94c4deff),
"pvmfw.img":(1048576,0xe574252b),
"super.img":(2015931164,0xb49265c5),
"userdata.img":(2249012,0x190c3cc2),
"vbmeta.img":(12288,0x3420dc75),
"vbmeta_system.img":(4096,0x7f378ffa),
"vbmeta_system_dlkm.img":(4096,0x6cbef1b9),
"vbmeta_vendor_dlkm.img":(4096,0xbdce398c),
"vendor_boot.img":(67108864,0x397a477b),
}
def need(ok,msg):
    if not ok:raise ValueError(msg)
def extract(p,d,pins=PINS,n=BYTES,md5_pin=MD5):
    need(p.is_absolute() and p.resolve(strict=True)==p and p.is_file() and p.stat().st_size==n,"unexpected guest seed ZIP")
    need(d.is_absolute() and d.parent.resolve(strict=True)==d.parent and not d.exists()
         and not d.is_symlink(),"guest overlays must start in fresh private scratch")
    before=p.stat()
    with os.fdopen(os.open(p,os.O_RDONLY|os.O_CLOEXEC|os.O_NOFOLLOW),"rb") as raw:
        fd0=os.fstat(raw.fileno())
        need((fd0.st_dev,fd0.st_ino)==(before.st_dev,before.st_ino),"ZIP inode changed")
        h=hashlib.sha256();m=hashlib.md5(usedforsecurity=False)
        while block:=raw.read(2*1024*1024):
            h.update(block);m.update(block)
        need(m.hexdigest()==md5_pin,"external object integrity")
        raw.seek(0)
        with zipfile.ZipFile(raw) as z:
            entries=z.infolist()
            need(len(entries)==len(pins) and {i.filename for i in entries}==set(pins),"wrong partition set")
            for entry in entries:
                fm=(entry.external_attr>>16)&0xffff
                need((entry.file_size,entry.CRC)==pins[entry.filename] and not entry.flag_bits&1
                     and not entry.is_dir() and not stat.S_ISLNK(fm),"partition metadata differs")
            d.mkdir(mode=0o700)
            receipts={}
            for entry in entries:
                out=d/entry.filename
                hash_=hashlib.sha256();count=0
                with z.open(entry) as stream,out.open("xb") as dest:
                    while data:=stream.read(2*1024*1024):
                        count+=len(data)
                        need(count<=entry.file_size,"partition exceeded size")
                        hash_.update(data);dest.write(data)
                need(count==entry.file_size,"partition truncated")
                receipts[entry.filename]={"bytes":count,"sha256":hash_.hexdigest()}
        after=os.fstat(raw.fileno())
        need((fd0.st_size,fd0.st_mtime_ns,fd0.st_ctime_ns)==(after.st_size,after.st_mtime_ns,after.st_ctime_ns),"archive bytes changed")
    return {"source_build":"17174557","observed_zip_sha256":h.hexdigest(),
            "guest_seed_partitions":receipts,"guest_booted":False}
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("zip",type=Path);p.add_argument("scratch",type=Path);a=p.parse_args()
    os.umask(0o077)
    try:print("EIDOLITH_AOSP_GUEST_SEED "+json.dumps(extract(a.zip,a.scratch),sort_keys=True))
    except (OSError,ValueError,zipfile.BadZipFile) as e:sys.exit("EIDOLITH_AOSP_GUEST_NONPASS "+str(e))
