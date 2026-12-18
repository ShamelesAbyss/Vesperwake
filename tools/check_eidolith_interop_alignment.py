#!/usr/bin/env python3
"""Check each packaged shared library using the NDK's ELF program headers."""
import argparse
from pathlib import Path
import re
import subprocess
import tempfile
import zipfile

PAGE = 16 * 1024


def verify(apk: Path, readelf: Path) -> None:
    with zipfile.ZipFile(apk) as archive, tempfile.TemporaryDirectory() as tmp:
        libraries = [member for member in archive.infolist()
                     if member.filename.startswith("lib/") and member.filename.endswith(".so")]
        names = [member.filename for member in libraries]
        if len(names) != len(set(names)) or "lib/arm64-v8a/libvesper_wsi.so" not in names:
            raise ValueError("missing native witness or duplicate native entries")
        for member in libraries:
            if member.compress_type != zipfile.ZIP_STORED or member.flag_bits & 1:
                raise ValueError(f"{member.filename}: native library must be stored unencrypted")
            # Fixed safe filename: no archive paths or symlinks are extracted.
            elf = Path(tmp) / "member.so"
            elf.write_bytes(archive.read(member))
            headers = subprocess.check_output([str(readelf), "--wide", "--program-headers", str(elf)], text=True)
            loads = [line.split() for line in headers.splitlines() if re.match(r"^\s*LOAD\s+", line)]
            if not loads:
                raise ValueError(f"{member.filename}: no ELF PT_LOAD segments")
            for load in loads:
                offset, vaddr, align = (int(load[i], 16) for i in (1, 2, -1))
                if align < PAGE or align & (align - 1) or (offset - vaddr) % align:
                    raise ValueError(
                        f"{member.filename}: incompatible PT_LOAD offset={offset:#x} "
                        f"vaddr={vaddr:#x} align={align:#x}"
                    )
            print(f"{member.filename}: {len(loads)} PT_LOAD segments, minimum alignment "
                  f"{min(int(load[-1], 16) for load in loads):#x}")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--readelf", type=Path, required=True)
    parser.add_argument("apk", type=Path)
    args = parser.parse_args()
    try:
        verify(args.apk, args.readelf)
    except (ValueError, IndexError, OSError, zipfile.BadZipFile, subprocess.CalledProcessError) as exc:
        parser.exit(1, f"16 KiB ELF compatibility check failed: {exc}\n")


if __name__ == "__main__":
    main()
