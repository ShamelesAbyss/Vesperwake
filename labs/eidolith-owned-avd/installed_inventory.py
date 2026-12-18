# SPDX-License-Identifier: Apache-2.0
"""Read-only fingerprint of an SDK-manager-installed emulator package."""
from hashlib import file_digest
import os
from pathlib import Path
import stat
import xml.etree.ElementTree as ET
from zipfile import ZipFile

from stage_sdk import ENVELOPES, validate_members
from verify_sdk_archives import ARCHIVES

NAME="official-emulator-linux_x64-16970787.zip"
EXPECTED_REVISION=(37,3,10)
XML_LIMIT=262144


def descriptor(p):
    flags=os.O_RDONLY|os.O_CLOEXEC|os.O_NOFOLLOW
    fd=os.open(p,flags)
    with os.fdopen(fd,'rb') as stream:
        st=os.fstat(stream.fileno())
        if not stat.S_ISREG(st.st_mode) or not 0 < st.st_size <= XML_LIMIT:
            raise ValueError("SDK_DESCRIPTOR_SIZE_OR_TYPE")
        raw=stream.read(XML_LIMIT+1)
    if len(raw)!=st.st_size or b"<!DOCTYPE" in raw.upper() or b"<!ENTITY" in raw.upper():
        raise ValueError("SDK_DESCRIPTOR_XML")
    try:
        root=ET.fromstring(raw)
    except ET.ParseError as exc:
        raise ValueError("SDK_DESCRIPTOR_XML") from exc
    def local(tag): return tag.rsplit("}",1)[-1]
    if local(root.tag)!="repository":
        raise ValueError("SDK_DESCRIPTOR_REPOSITORY")
    packages=[e for e in root if local(e.tag)=="localPackage"]
    if len(packages)!=1 or packages[0].get("path")!="emulator" or any(local(e.tag)=="remotePackage" for e in root):
        raise ValueError("SDK_DESCRIPTOR_PATH")
    revs=[e for e in packages[0] if local(e.tag)=="revision"]
    if len(revs)!=1:
        raise ValueError("SDK_DESCRIPTOR_REVISION")
    fields={}
    for child in revs[0]:
        key=local(child.tag)
        if key in fields or key not in {"major","minor","micro"}:
            raise ValueError("SDK_DESCRIPTOR_REVISION")
        fields[key]=child.text or ""
    numbers=tuple(fields.get(name,"0") for name in ("major","minor","micro"))
    if any(not (value.isascii() and value.isdigit() and len(value)<=3) for value in numbers):
        raise ValueError("SDK_DESCRIPTOR_REVISION")
    revision=tuple(int(value) for value in numbers)
    if revision!=EXPECTED_REVISION:
        raise ValueError("SDK_DESCRIPTOR_REVISION")
    return revision


def compare_tree(package_root,archive,limit):
    if not package_root.is_absolute() or package_root.resolve()!=package_root or not package_root.is_dir():
        raise ValueError("SDK_PACKAGE_ROOT")
    expected={}
    explicit_dirs=set()
    for path,e,mode in validate_members(archive,limit):
        rel=Path(*path.parts[1:])
        if e.is_dir():
            if rel!=Path("."):
                explicit_dirs.add(rel)
        elif rel!=Path("package.xml"):
            expected[rel]=(e,mode)
        else:
            raise ValueError("SDK_DESCRIPTOR_NOT_FROM_INSTALL")
    needed_dirs=set(explicit_dirs)
    for name in set(expected)|explicit_dirs:
        needed_dirs.update(name.parents)
    needed_dirs.discard(Path("."))
    seen=set()
    visited_dirs=set()
    for top,dirs,files in os.walk(package_root,followlinks=False):
        location=Path(top)
        for name in dirs:
            p=location/name
            rel=p.relative_to(package_root)
            if not stat.S_ISDIR(p.lstat().st_mode) or rel not in needed_dirs:
                raise ValueError("SDK_DIRECTORY_INVENTORY")
            visited_dirs.add(rel)
        for name in files:
            p=location/name
            rel=p.relative_to(package_root)
            if not stat.S_ISREG(p.lstat().st_mode):
                raise ValueError("SDK_MEMBER_TYPE")
            if rel==Path("package.xml"):
                continue
            reference=expected.get(rel)
            if reference is None:
                raise ValueError("SDK_MEMBER_INVENTORY")
            e,mode=reference
            flags=os.O_RDONLY|os.O_CLOEXEC|os.O_NOFOLLOW
            with os.fdopen(os.open(p,flags),'rb') as actual:
                st=os.fstat(actual.fileno())
                if (not stat.S_ISREG(st.st_mode) or st.st_size!=e.file_size
                        or bool(st.st_mode&stat.S_IXUSR)!=bool(mode&stat.S_IXUSR)):
                    raise ValueError("SDK_MEMBER_MODE_OR_SIZE")
                actual_sha=file_digest(actual,'sha256').digest()
            with archive.open(e) as pinned:
                if file_digest(pinned,'sha256').digest()!=actual_sha:
                    raise ValueError("SDK_MEMBER_HASH")
            seen.add(rel)
    if seen!=expected.keys() or visited_dirs!=needed_dirs:
        raise ValueError("SDK_MEMBER_INVENTORY")
    return len(seen)


def verify_installed(root:Path,pinned_archive:Path):
    revision=descriptor(root/"package.xml")
    _,length,_,digest,_=next(x for x in ARCHIVES if x[0]==NAME)
    flags=os.O_RDONLY|os.O_CLOEXEC|os.O_NOFOLLOW
    with os.fdopen(os.open(pinned_archive,flags),'rb') as stream:
        s=os.fstat(stream.fileno())
        if not stat.S_ISREG(s.st_mode) or s.st_size!=length or file_digest(stream,'sha256').hexdigest()!=digest:
            raise ValueError("SDK_ARCHIVE_PIN")
        stream.seek(0)
        with ZipFile(stream) as archive:
            count=compare_tree(root,archive,ENVELOPES[NAME])
    return revision,count
