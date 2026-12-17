#!/usr/bin/env python3
"""Require exact original cinematic bytes and a seekable, stored APK entry."""
import hashlib
from pathlib import Path
import sys
import zipfile

MASTER_PATH = "assets/vesperwake-opening-cinematic.mp4"
MASTER_SHA256 = "2506bc2bc9c202dee66a95c18b0c582dc3e3458d0711b413ca983c427e158000"
MASTER_BYTES = 44_709_752

def verify(apk):
    with zipfile.ZipFile(apk) as archive:
        matches = [z for z in archive.infolist() if z.filename == MASTER_PATH]
        if len(matches) != 1:
            raise ValueError("Expected exactly one standard package entry for the opening")
        entry = matches[0]
        if entry.compress_type != zipfile.ZIP_STORED or entry.file_size != MASTER_BYTES:
            raise ValueError("Opening must be stored without recompression")
        with archive.open(entry) as video:
            if hashlib.file_digest(video, "sha256").hexdigest() != MASTER_SHA256:
                raise ValueError("Packaged cinematic no longer matches the original master")
    return MASTER_SHA256

if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: verify_cinematic_apk.py APK")
    print(verify(Path(sys.argv[1])))
