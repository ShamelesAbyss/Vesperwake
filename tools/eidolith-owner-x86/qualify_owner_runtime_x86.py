#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Independent x86-64 preinstall gate, exact cb319 ARM source parity only.

Run out of the clean owner source checkout. Local emulator harness only.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import struct
import zipfile
import xml.etree.ElementTree as ET

from qualify_eidolith_owner_field_apk import (
    APP, FILM, LAUNCHER, NS, PACKAGE, apk_manifest, require, run,
    validate_cinematic, validate_signer,
)

HEAD = "cb319f5b59a59d026e87876f57c7151312601c97"
ROUTE = "95c3dab2c5817d478f35df121373ed7df313f4636861abba55642911881a82db"
ARM_APK = "a55e3fff4e2db3398dc7945a5a87804f1cd542b945930401fcbb3afab2d08b41"
ABI = "x86_64"
REQUIRED = {f"lib/{ABI}/libvesper_eidolith_lab.so", f"lib/{ABI}/libvesper_wsi.so"}
PAGE = 16 * 1024


def assets(apk, manifest):
    with apk.open("assets/" + FILM) as f:
        literal = hashlib.file_digest(f, "sha256").hexdigest()
    require(literal == "2506bc2bc9c202dee66a95c18b0c582dc3e3458d0711b413ca983c427e158000",
            "Cinematic differs from the independently confirmed canonical asset")
    return validate_cinematic(apk, apk.namelist(), manifest["source_files"]["assets/cinematics/" + FILM]["sha256"])


def machine_libs(apk):
    members = {m.filename: m for m in apk.infolist()
               if m.filename.startswith("lib/") and m.filename.endswith(".so")}
    require(REQUIRED <= set(members) <= REQUIRED | {f"lib/{ABI}/libc++_shared.so"}, "Unexpected x86 library list")
    for member in members.values():
        require(member.compress_type == zipfile.ZIP_STORED, "Expected uncompressed native ELF")
        d = apk.read(member)
        require(len(d) >= 64 and d[:6] == b"\x7fELF\x02\x01" and
                struct.unpack_from("<HH",d,16) == (3,62), "Not x86-64 ELF64")
        phoff = struct.unpack_from("<Q",d,32)[0]
        entsize, count = struct.unpack_from("<HH",d,54)
        require(entsize == 56 and count > 0 and phoff+entsize*count <= len(d), "Bad program headers")
        loads = []
        for off in range(phoff, phoff+entsize*count, entsize):
            typ, _, offset, vaddr, _, file_size, mem_size, align = struct.unpack_from("<II6Q", d, off)
            if typ == 1:
                require(align >= PAGE and align & (align-1) == 0 and (offset-vaddr) % align == 0 and
                        file_size <= mem_size and offset+file_size <= len(d),
                        f"Misaligned ELF PT_LOAD in {member.filename}")
                loads.append(align)
        require(loads, "ELF PT_LOAD missing")
    return sorted(members)


def test_role(xml):
    data = ET.fromstring(xml)
    require(data.tag == "manifest" and data.get("package") == PACKAGE + ".test", "Wrong test APK package ID")
    inst = data.findall("instrumentation")
    require(len(inst) == 1 and inst[0].get(NS + "targetPackage") == PACKAGE and
            inst[0].get(NS + "name") == "com.shamelessabyss.vesperwake.eidolith.EidolithStrataFixtureSmoke",
            "Wrong instrumentation target/runner")


def test_apk(args, signer):
    with args.test_apk.open("rb") as f:
        digest = hashlib.file_digest(f, "sha256").hexdigest()
    require(digest == args.expected_test_apk_sha256, "Unexpected exact emulator test APK")
    test_role(run(args.apkanalyzer, "manifest", "print", args.test_apk))
    validate_signer(run(args.apksigner, "verify", "--verbose", "--print-certs", args.test_apk), signer)
    with zipfile.ZipFile(args.test_apk) as z:
        require(len(z.namelist()) == len(set(z.namelist())) and z.testzip() is None, "Test ZIP integrity failed")
        require(any(b"EidolithOwnerFieldHostedSmoke" in z.read(p) for p in z.namelist()
                    if re.fullmatch(r"classes(?:[0-9]+)?\.dex", p)), "Hosted fixture class missing")
    return digest


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for key in ("apk", "route-manifest", "apkanalyzer", "apksigner", "zipalign"):
        parser.add_argument("--" + key, required=True, type=Path)
    for key in ("expected-debug-cert-sha256", "expected-apk-sha256"):
        parser.add_argument("--" + key, required=True)
    parser.add_argument("--test-apk", type=Path)
    parser.add_argument("--expected-test-apk-sha256")
    args = parser.parse_args()
    require(bool(args.test_apk) == bool(args.expected_test_apk_sha256), "Test APK requires independent byte pin")
    report = args.route_manifest.read_bytes()
    manifest = json.loads(report)
    require(hashlib.sha256(report).hexdigest() == ROUTE and
            manifest["source_revision"] == manifest["feature_revision"] == HEAD, "Source differs from exact owner APK")
    with args.apk.open("rb") as signed:
        apk_sha = hashlib.file_digest(signed, "sha256").hexdigest()
    require(apk_sha == args.expected_apk_sha256 and apk_sha != ARM_APK, "Unexpected exact emulator APK")
    apk_manifest(run(args.apkanalyzer, "manifest", "print", args.apk))
    signer = validate_signer(run(args.apksigner, "verify", "--verbose", "--print-certs", args.apk),
                             args.expected_debug_cert_sha256)
    run(args.zipalign, "-c", "-P", "16", "4", args.apk)
    with zipfile.ZipFile(args.apk) as apk:
        names = apk.namelist()
        require(len(names) == len(set(names)) and apk.testzip() is None, "APK ZIP integrity failed")
        movie = assets(apk, manifest)
        libs = machine_libs(apk)
        dexes = [apk.read(n) for n in names if re.fullmatch(r"classes(?:[0-9]+)?\.dex", n)]
        for marker in (HEAD, ROUTE, "EIDOLITH_FIELD_NOADB_LOCAL_PANEL_V1"):
            require(any(marker.encode()+b"\0" in dex for dex in dexes), "APK lacks exact route markers")
        wsi = apk.read(f"lib/{ABI}/libvesper_wsi.so")
        for symbol in ("nativeOpen", "nativeSubmit", "nativePoll", "nativeTake", "nativeClose", "nativeQuarantine"):
            require(("Java_com_shamelessabyss_vesperwake_eidolith_EidolithFieldNativeTerrain_" +
                     symbol).encode()+b"\0" in wsi, "Wrong Field JNI profile")
    test_sha = test_apk(args, signer) if args.test_apk else None
    print(json.dumps(dict(test_apk_sha256=test_sha, qualification="disposable-x86-qemu-packaging-only",
                          not_owner_apk=True, application=APP, package=PACKAGE, launcher=LAUNCHER,
                          abi=ABI, apk_sha256=apk_sha, debug_certificate_sha256=signer,
                          source_revision=HEAD, route_sha256=ROUTE,
                          cinematic_sha256=movie, native_libraries=libs), sort_keys=True))


if __name__ == "__main__": main()
