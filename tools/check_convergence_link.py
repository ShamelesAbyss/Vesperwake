#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Inspect an Android ARM64 build on its producing host. No target code runs.

Run after :app:assembleRelease, with the same NDK bin directory as the build.
Supply --apk for a different signed copy of the same candidate. The unstripped
library and Rust staticlib must still be present. This supplements verify_apk.py.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
SONAME = "libvesper_eidolith.so"
MEMBER = "lib/arm64-v8a/" + SONAME
FFI = {"eidolith_runtime_create_v2", "eidolith_world_create_unified_v1"}
JNI = {"Java_com_shamelessabyss_vesperwake_EidolithNativeRuntime_native" + name
       for name in ("Create", "AttachSurface", "BeginWorldSession", "ApplyTileEdit")}
# Match real crate or namespace spellings, including mangled Rust crate names
# and object names. Plain Mycelith gameplay identifiers are legitimate here.
EXCLUDED = (
    b"eidolith_prometheus", b"eidolith-prometheus", b"prometheus::",
    b"eidolith_cosmogenesis_3d", b"eidolith-cosmogenesis-3d", b"cosmogenesis_3d",
    b"cosmogenesis3d", b"cosmogenesis-3d", b"eidolith_3d", b"eidolith-3d",
    b"eidolith3d", b"eidolith_universalis", b"eidolith-universalis",
)


def require(ok, error):
    if not ok:
        raise ValueError(error)


def reject_forbidden(data, label):
    lower = data.lower()
    for word in EXCLUDED:
        require(word not in lower, f"{label} contains excluded marker {word.decode()}")


def sha(data):
    return hashlib.sha256(data).hexdigest()


def llvm(ndk, tool, image, *options):
    exe = ndk / ("llvm-" + tool + (".exe" if os.name == "nt" else ""))
    # Never scan the caller's absolute checkout name as a symbol.
    output = subprocess.run([str(exe), *options, image.name], cwd=image.parent,
                            capture_output=True, check=True)
    require(not output.stderr, f"{tool} incomplete: {output.stderr[:180]!r}")
    return output.stdout


def symbols(ndk, image, *, dynamic=False):
    raw = llvm(ndk, "nm", image, *(["--dynamic"] if dynamic else []))
    reject_forbidden(raw, image.name + " symbols")
    names = {value.decode("ascii") for value in re.findall(
        rb"^[a-fA-F0-9]+\s+T\s+([A-Za-z0-9_]+)\r?$", raw, re.M)}
    require(FFI <= names, "Missing public EIDOLITH 2D exports")
    if dynamic:
        require(JNI <= names, "Missing Android native session API")
    # Rust v0 symbols carry crate disambiguators. Compare these before
    # stripping so an unrelated .a with the same public C ABI cannot stand
    # in for the linked release. C++ uses a different mangling convention.
    rust = {n.split(b".llvm.", 1)[0] for n in re.findall(
        rb"^[a-fA-F0-9]+\s+[tT]\s+(_R\S+)", raw, re.M)
        if b"8eidolith" in n or b"12eidolith_ffi" in n}
    return names, rust


def verify(ndk, archive, merged, apk):
    archive, merged, apk = [p.resolve(strict=True) for p in (archive, merged, apk)]
    ndk = ndk.resolve(strict=True)
    local = archive.read_bytes()
    require(local.startswith(b"!<arch>\n"), "Expected self-contained Rust static archive")
    reject_forbidden(local, "Rust archive")
    headers = llvm(ndk, "readelf", archive, "--file-header")
    cpus = re.findall(rb"^\s*Machine:\s+(\S+)", headers, re.M)
    require(cpus and set(cpus) == {b"AArch64"} and headers.count(b"ELF64") == len(cpus),
            "Expected only ARM64 object files in Rust archive")
    exports, archive_rust = symbols(ndk, archive)
    native = merged.read_bytes()
    reject_forbidden(native, "Merged ELF")
    require(b".symtab" in llvm(ndk, "readelf", merged, "--sections", "--wide"),
            "Unstripped merged ELF required")
    linked, linked_rust = symbols(ndk, merged)
    require(all(any(needle in n for n in linked_rust) for needle in (b"8eidolith", b"12eidolith_ffi"))
            and linked_rust <= archive_rust, "Unrelated Rust archive or missing engine symbols")
    # No second runtime should provide additional eidolith_* C entry points.
    c_api = {s for s in linked if s.startswith("eidolith_")}
    require(c_api <= exports, "C API in linked image differs from Rust archive")
    with zipfile.ZipFile(apk) as package:
        require([n for n in package.namelist() if n.endswith(".so")] == [MEMBER],
                "Expected only the standard ARM64 native library")
        entry = package.getinfo(MEMBER)
        require(entry.compress_type == zipfile.ZIP_STORED and 0 < entry.file_size <= 16*1024*1024,
                "Unexpected native payload")
        packed = package.read(entry)
    reject_forbidden(packed, "Packaged native ELF")
    with tempfile.TemporaryDirectory(prefix="convergence-") as scratch:
        stripped = Path(scratch)/SONAME
        llvm(ndk, "strip", merged, "--strip-unneeded", "-o", str(stripped))
        require(stripped.read_bytes() == packed, "APK .so is not the exact stripped merged binary")
        elf = llvm(ndk, "readelf", stripped, "--file-header", "--program-headers", "--dynamic", "--wide")
        require(b"ELF64" in elf and b"AArch64" in elf and b"DYN (Shared object file)" in elf and
                b"[libvulkan.so]" in elf, "ARM64 Vulkan runtime required")
        loads = [line.split() for line in elf.splitlines() if line.strip().startswith(b"LOAD ")]
        require(loads and all(int(x[-1], 16) >= 16384 and
                int(x[1], 16) % 16384 == int(x[2], 16) % 16384 for x in loads),
                "Incompatible 16 KiB ELF segment alignment")
        dynamic, _ = symbols(ndk, stripped, dynamic=True)
        require(FFI <= c_api and dynamic <= linked, "Changed dynamic exports")
    return dict(archive_sha256=sha(local), objects=len(cpus), matched_rust=len(linked_rust), linked_api=len(c_api),
                merged_sha256=sha(native), packaged_sha256=sha(packed), load_count=len(loads),
                exported_entries=len(dynamic), native_bytes=len(packed), forbidden_markers=0)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ndk-bin", type=Path, required=True)
    parser.add_argument("--ffi", type=Path, default=ROOT/"engine/eidolith-ffi/target/aarch64-linux-android/release/libeidolith_ffi.a")
    parser.add_argument("--merged", type=Path, default=ROOT/"app/build/intermediates/merged_native_libs/release/mergeReleaseNativeLibs/out"/MEMBER)
    parser.add_argument("--apk", type=Path, default=ROOT/"app/build/outputs/apk/release/app-release-unsigned.apk")
    args = parser.parse_args()
    print("CONVERGENCE_ARM_LINK_PASS", json.dumps(verify(args.ndk_bin, args.ffi, args.merged, args.apk), sort_keys=True))
