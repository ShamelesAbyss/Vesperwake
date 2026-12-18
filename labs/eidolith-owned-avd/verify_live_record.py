# SPDX-License-Identifier: Apache-2.0
"""Confirm stable OEM record and already-present license before SDK install."""
import hashlib
import os
from pathlib import Path
import stat
import sys
import xml.etree.ElementTree as ET

SHA1="efa68a6b3c661d18699d5c026771d5911cdc2f83"
SHA256="1f8729233617b193fd619213792ae16a41b95d2bbbf525dfe66998252ba68b16"


def bounded_file(path,limit):
    fd=os.open(path,os.O_RDONLY|os.O_CLOEXEC|os.O_NOFOLLOW)
    with os.fdopen(fd,'rb') as f:
        s=os.fstat(f.fileno())
        if not stat.S_ISREG(s.st_mode) or not 0<s.st_size<=limit:
            raise ValueError("LIVE_RECORD_FILE")
        raw=f.read(limit+1)
    if len(raw)!=s.st_size:
        raise ValueError("LIVE_RECORD_SIZE")
    return raw


def verify(feed,licenses):
    if b"<!DOCTYPE" in feed.upper() or b"<!ENTITY" in feed.upper():
        raise ValueError("LIVE_RECORD_XML")
    r=ET.fromstring(feed)
    def local(e): return e.tag.rsplit("}",1)[-1]
    license_text=[e.text for e in r if local(e)=="license" and e.get("id")=="android-sdk-license"]
    if len(license_text)!=1 or not license_text[0]:
        raise ValueError("LIVE_RECORD_LICENSE")
    raw=license_text[0].encode("utf-8")
    if hashlib.sha1(raw).hexdigest()!=SHA1 or hashlib.sha256(raw).hexdigest()!=SHA256:
        raise ValueError("LIVE_RECORD_LICENSE")
    if SHA1.encode("ascii") not in licenses.splitlines():
        raise ValueError("RUNNER_LICENSE_NOT_ALREADY_RECORDED")
    records=[]
    for e in r:
        if local(e)!="remotePackage" or e.get("path")!="emulator":
            continue
        channel=[n.get("ref") for n in e if local(n)=="channelRef"]
        if channel!=["channel-0"]:
            continue
        rev=[n for n in e if local(n)=="revision"]
        if len(rev)!=1 or {local(n):n.text for n in rev[0]}!={"major":"37","minor":"3","micro":"10"}:
            raise ValueError("LIVE_RECORD_REVISION")
        if [n.get("ref") for n in e if local(n)=="uses-license"]!=["android-sdk-license"]:
            raise ValueError("LIVE_RECORD_LICENSE")
        for a in (n for n in e.iter() if local(n)=="archive"):
            vals={local(n):n.text for n in a.iter()}
            if vals.get("host-os")=="linux" and vals.get("host-arch")=="x64":
                cs=[n for n in a.iter() if local(n)=="checksum"]
                if len(cs)!=1 or cs[0].attrib!={"type":"sha1"}:
                    raise ValueError("LIVE_RECORD_CHECKSUM")
                records.append((vals.get("url"),vals.get("size"),cs[0].text))
    if records!=[("emulator-linux_x64-16970787.zip","350068887","5f7314368fc6c05c937f6991bb4106214dc389e7")]:
        raise ValueError("LIVE_RECORD_ARCHIVE")


if __name__=="__main__":
    if len(sys.argv)!=3:
        raise SystemExit("AVD_SDK_INSTALL_PREFLIGHT_USAGE")
    try:
        verify(bounded_file(Path(sys.argv[1]),4_000_000),bounded_file(Path(sys.argv[2]),65536))
    except (OSError,ValueError,ET.ParseError) as exc:
        reason=exc.args[0] if type(exc) is ValueError and exc.args else "INPUT"
        raise SystemExit("AVD_SDK_INSTALL_PREFLIGHT_NONPASS_"+reason)
    print("AVD_OEM_PIN_AND_EXISTING_LICENSE_RECORD_PASS")
