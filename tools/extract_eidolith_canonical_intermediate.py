#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Read a single sealed earlier QA ZIP without extracting any unrelated members."""
import hashlib
from pathlib import Path
import re
import stat
import sys
from zipfile import ZipFile, BadZipFile, ZIP_DEFLATED, ZIP_STORED

OUTER="cb0d0598982fae14ba6c59b24497cbe72810e2254dd5459457667bcd043281b5"
SIZES={
    "SHA256SUMS":1153, "canonical-finished-srgb-bank.rgba":552960,
    "commit.txt":41, "compact.edtp":1056, "compact.expected.rgba":2442240,
    "complete.txt":531, "edtp-calibration.paths":676,"edtp-calibration.sha256":1502,
    "eidolith-canonical-calibration-source.sha256":796, "fold-size.edtp":5616,
    "fold-size.expected.rgba":17870208,"instrumentation.txt":622,"shader.sha256":99,"vulkan.txt":303,
}
REQUIRED={
    "canonical-finished-srgb-bank.rgba", "commit.txt", "compact.edtp",
    "compact.expected.rgba", "fold-size.edtp", "fold-size.expected.rgba",
}

def require(valid, message):
    if not valid:
        raise ValueError(message)

def sha(raw):
    return hashlib.sha256(raw).hexdigest()

def unpack(path,out):
    require(path.stat().st_size==147539, "archive size mismatch")
    require(sha(path.read_bytes())==OUTER,"archive SHA256 mismatch")
    with ZipFile(path) as z:
        entries=z.infolist()
        names={f.filename for f in entries}
        require(len(entries)==len(SIZES) and names==SIZES.keys(),"only exact sealed ZIP entries accepted")
        for f in entries:
            mode=stat.S_IFMT(f.external_attr >> 16)
            require(mode in (0,stat.S_IFREG) and not f.is_dir() and f.compress_type in (ZIP_DEFLATED,ZIP_STORED),
                    "unexpected ZIP entry class")
            require(f.file_size==SIZES[f.filename],"wrong uncompressed size")
        require(z.testzip() is None,"ZIP member CRC failure")
        lines=z.read("SHA256SUMS").decode("ascii").splitlines()
        hashes={}
        for line in lines:
            match=re.fullmatch(r"([0-9a-f]{64})  \./([a-z0-9.-]+)",line)
            require(match is not None,"noncanonical SHA entry")
            hash_,name=match.groups()
            require(name not in hashes,"duplicate manifest entry")
            hashes[name]=hash_
        require(hashes.keys()==names-{"SHA256SUMS"},"checksum does not cover exact sealed list")
        for name,digest in hashes.items():
            require(sha(z.read(name))==digest,f"{name} digest mismatch")
        out.mkdir(exist_ok=False)
        for name in sorted(REQUIRED):
            (out/name).write_bytes(z.read(name))
    print("EIDOLITH_ORIGIN_ZERO_SOURCE_PASS: outer SHA256, 14 member CRCs, 13 content checksums, six permitted files")
if __name__=="__main__":
    try:
        if len(sys.argv)!=3:
            raise ValueError("usage: extract_eidolith_canonical_intermediate.py ZIP NEW-DIRECTORY")
        unpack(Path(sys.argv[1]),Path(sys.argv[2]))
    except (OSError,ValueError,BadZipFile) as exc:
        sys.exit("sealed calibration refused: "+str(exc))
