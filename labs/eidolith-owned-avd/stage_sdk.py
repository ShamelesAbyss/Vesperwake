# SPDX-License-Identifier: Apache-2.0
"""Stage pinned QA archives in an owned temporary SDK. No tool execution."""
from dataclasses import dataclass
from hashlib import file_digest
import os
from pathlib import Path, PurePosixPath
import stat
from zipfile import ZipFile, ZIP_DEFLATED, ZIP_STORED

from verify_sdk_archives import ARCHIVES


@dataclass(frozen=True)
class Envelope:
    prefix: str
    entries: int
    expanded: int


ENVELOPES = {
    'official-commandlinetools-linux-15859902.zip': Envelope('cmdline-tools', 141, 181805618),
    'official-platform-tools_r37.0.3-linux.zip': Envelope('platform-tools', 12, 22869813),
    'official-emulator-linux_x64-16970787.zip': Envelope('emulator', 451, 892942977),
    'official-api35-default-x86_64-r02.zip': Envelope('x86_64', 24, 1777735194),
}


def validate_members(archive: ZipFile, limit: Envelope):
    entries = archive.infolist()
    if len(entries) != limit.entries or sum(e.file_size for e in entries) != limit.expanded:
        raise ValueError('archive envelope')
    paths = {}
    for e in entries:
        name = e.orig_filename
        parts = name.removesuffix('/').split('/')
        if (name != e.filename or any(c in name for c in ('\\', '\0'))
                or any(ord(c) < 32 or ord(c) == 127 for c in name)
                or any(x in ('', '.', '..') for x in parts)
                or parts[0] != limit.prefix
                or (len(parts) == 1 and not e.is_dir())):
            raise ValueError('archive member path')
        mode = (e.external_attr >> 16) & 0xffff
        expected = stat.S_IFDIR if e.is_dir() else stat.S_IFREG
        if stat.S_IFMT(mode) != expected or mode & 0o7000 or e.flag_bits & 1:
            raise ValueError('archive member type')
        if e.compress_type not in (ZIP_STORED,ZIP_DEFLATED) or e.is_dir() and e.file_size:
            raise ValueError('archive member compression')
        p = PurePosixPath(*parts)
        key = p.as_posix().casefold()
        if key in paths:
            raise ValueError('archive duplicate path')
        paths[key] = (p,e,mode)
    for p,e,mode in paths.values():
        for ancestor in p.parents:
            other = paths.get(ancestor.as_posix().casefold())
            if other is not None and (other[0] != ancestor or not other[1].is_dir()):
                raise ValueError('archive parent conflict')
    return tuple(paths.values())


def stage_archive(source_path: Path, parent: Path, archive_name: str):
    st = parent.lstat()
    if (not stat.S_ISDIR(st.st_mode) or st.st_uid != os.getuid()
            or stat.S_IMODE(st.st_mode) != 0o700 or parent.resolve() != parent):
        raise ValueError('nonprivate destination')
    contract = next((row for row in ARCHIVES if row[0] == archive_name),None)
    if contract is None:
        raise ValueError('unapproved archive')
    _, size, _, digest, _ = contract
    env = ENVELOPES[archive_name]
    if (parent / env.prefix).exists() or (parent / env.prefix).is_symlink():
        raise ValueError('destination already present')
    filefd = os.open(source_path, os.O_RDONLY|os.O_CLOEXEC|os.O_NOFOLLOW)
    with os.fdopen(filefd,'rb') as file:
        fst = os.fstat(file.fileno())
        if not stat.S_ISREG(fst.st_mode) or fst.st_size != size or file_digest(file,'sha256').hexdigest() != digest:
            raise ValueError('archive pin')
        file.seek(0)
        with ZipFile(file) as z:
            entries = validate_members(z, env)
            (parent / env.prefix).mkdir(mode=0o700)
            for p,e,mode in entries:
                target = parent.joinpath(*p.parts)
                if e.is_dir():
                    target.mkdir(mode=0o700,parents=True,exist_ok=True)
                    continue
                target.parent.mkdir(mode=0o700,parents=True,exist_ok=True)
                executable = bool(mode & stat.S_IXUSR)
                fd = os.open(target, os.O_CREAT|os.O_EXCL|os.O_WRONLY|os.O_CLOEXEC|os.O_NOFOLLOW, 0o700 if executable else 0o600)
                with os.fdopen(fd,'wb') as out,z.open(e) as member:
                    copied = 0
                    while True:
                        chunk = member.read(min(1024*1024,e.file_size-copied+1))
                        if not chunk:
                            break
                        copied += len(chunk)
                        if copied > e.file_size:
                            raise ValueError('archive member exceeds size')
                        out.write(chunk)
                    if copied != e.file_size:
                        raise ValueError('archive truncated member')
            return len(entries)
