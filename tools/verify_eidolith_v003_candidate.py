#!/usr/bin/env python3
"""Opt-in EIDOLITH v0.0.3 candidate audit. Not a publish/signing gate or on-device test."""
import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import struct
import subprocess
import sys
import zipfile

PKG = "com.shamelessabyss.vesperwake"
CERT = "4a7206a2417cbe0369b512351d5523f12bd4766003e2646587770a4438b3b47f"
PREVIOUS_SHA = "78817325d508ec174897ea9b6ad14160c42f2ee0b4d459a85b01f7830bd19920"
FILM = "assets/vesperwake-opening-cinematic.mp4"
FILM_BYTES = 44_709_752
FILM_SHA = "2506bc2bc9c202dee66a95c18b0c582dc3e3458d0711b413ca983c427e158000"
MACHINES = {"arm64-v8a": 183, "x86_64": 62}
# Proposed clean production target. Deliberately reject all current debug lab targets.
PRODUCTION_LIB = "libvesper_eidolith.so"
ALLOW = {f"lib/{abi}/{PRODUCTION_LIB}": machine for abi, machine in MACHINES.items()}
PKG_LINE = re.compile(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'", re.M)
CERT_LINE = re.compile(r"^Signer #\d+ certificate SHA-256 digest: ([a-fA-F0-9]{64})\s*$", re.M)
PAGE = 16384
APK_MAX = 128 * 1024 * 1024

class Rejected(ValueError):
    pass

def need(ok, message):
    if not ok:
        raise Rejected(message)

def digest(file):
    with file.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

def elf_loads(data, machine):
    need(len(data) >= 64 and data[:7] == b"\x7fELF\x02\x01\x01", "not little-endian ELF64")
    etype, actual = struct.unpack_from("<HH", data, 16)
    offset = struct.unpack_from("<Q", data, 32)[0]
    size, count = struct.unpack_from("<HH", data, 54)
    need(etype == 3 and actual == machine, "wrong ELF type or ABI")
    need(size == 56 and 0 < count < 1024 and offset >= 64 and offset + size * count <= len(data),
         "invalid ELF program table")
    loads = 0
    for i in range(count):
        kind, _, file_off, va, _, file_sz, mem_sz, align = struct.unpack_from(
            "<IIQQQQQQ", data, offset + i * size)
        if kind == 1:
            need(file_sz <= mem_sz and file_off + file_sz <= len(data), "invalid ELF PT_LOAD range")
            need(align >= PAGE and align & (align - 1) == 0 and file_off % align == va % align,
                 "ELF PT_LOAD alignment is below 16 KiB or incongruent")
            loads += 1
    need(loads > 0, "no ELF load segments")
    return loads

def archive(apk):
    need(apk.stat().st_size <= APK_MAX, "candidate APK exceeds 128 MiB local audit cap")
    locations = {}
    with zipfile.ZipFile(apk) as z:
        records = z.infolist()
        names = [entry.filename for entry in records]
        need(len(names) == len(set(names)), "duplicate ZIP member")
        for name in names:
            parts = PurePosixPath(name).parts
            need(parts and all(p not in ("..", "/", ".") for p in parts) and "\\" not in name,
                 "unsafe archive member")
        need(sum(entry.file_size for entry in records) <= 512 * 1024 * 1024, "unpacked audit cap exceeded")
        actual = {entry.filename for entry in records if not entry.is_dir() and
                  (entry.filename.startswith("lib/") or entry.filename.lower().endswith((".so", ".spv", ".spirv")))}
        need(actual == set(ALLOW), f"native/shader allowlist mismatch: unexpected={sorted(actual-set(ALLOW))}; "
                                   f"missing={sorted(set(ALLOW)-actual)}")
        need(FILM in names, "canonical packaged cinematic missing")
        cinema = z.getinfo(FILM)
        need(cinema.compress_type == zipfile.ZIP_STORED and cinema.file_size == FILM_BYTES,
             "unexpected cinematic compression or size")
        with z.open(cinema) as f:
            need(hashlib.file_digest(f, "sha256").hexdigest() == FILM_SHA, "cinematic master changed")
        for name, machine in ALLOW.items():
            member = z.getinfo(name)
            need(member.compress_type == zipfile.ZIP_STORED and member.file_size <= 64 * 1024 * 1024,
                 f"unexpected native compression or size: {name}")
            locations[name] = elf_loads(z.read(member), machine)
    return locations

def metadata(output, *, old=False):
    expected = (PKG, "2", "0.0.2") if old else (PKG, "3", "0.0.3")
    found = PKG_LINE.findall(output)
    need(found == [expected], f"expected manifest package/version {expected}; saw {found}")
    for name, value in (("minSdkVersion", 26), ("targetSdkVersion", 35)):
        need(re.findall(rf"^{name}:'([0-9]+)'", output, re.M) == [str(value)],
             f"unexpected {name}; do not silently change Android compatibility")
    launcher = re.findall(r"^launchable-activity: name='([^']+)'", output, re.M)
    need(launcher == [PKG + ".AwakeningActivity"], "unexpected launch activity")
    need("application-debuggable" not in output and "testOnly" not in output, "debug/test manifest")
    perms = re.findall(r"^uses-permission(?:-sdk-\d+)?: name='([^']+)'", output, re.M)
    need(perms == [PKG + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"], "unexpected requested permissions")

def no_test_components(output):
    need(not re.search(r"^\s*E: instrumentation\b", output, re.M), "APK declares an instrumentation runner")
    need(not re.search(r"android:(?:debuggable|testOnly)\([^)]*\)=(?:true|\(type 0x12\)0xffffffff)", output),
         "manifest enables debug or test-only mode")

def owner_cert(output):
    need([value.lower() for value in CERT_LINE.findall(output)] == [CERT], "not exactly the established Vesperwake signer")

def bind_evidence(report, apk_hash, expected_source):
    need(re.fullmatch(r"[0-9a-f]{40}", expected_source) is not None, "missing exact source commit")
    need(isinstance(report, dict) and report.get("schema") == "vesperwake-eidolith-upgrade-v1",
         "unexpected upgrade report schema")
    required = {"source_commit": expected_source, "apk_sha256": apk_hash, "previous_sha256": PREVIOUS_SHA,
                "package": PKG, "version_code": 3, "in_place_upgrade": True, "native_gameplay_active": True,
                "original_save_reopened": True, "inventory_preserved": True,
                "world_edits_preserved": True, "normal_launch": True}
    for field, expected in required.items():
        got = report.get(field)
        need(type(got) is type(expected) and got == expected, f"missing/mismatched evidence: {field}")

def run(exe, args):
    result = subprocess.run([str(exe), *map(str, args)], check=False, text=True, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, timeout=120)
    need(result.returncode == 0, f"{exe.name} exited {result.returncode}: {result.stdout[-800:]}")
    return result.stdout

def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--build-tools", type=Path, required=True)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--previous-apk", type=Path, required=True)
    parser.add_argument("--expected-source", required=True, help="trusted candidate full commit SHA")
    parser.add_argument("--upgrade-report", type=Path, required=True, help="independently supplied same-APK device result")
    a = parser.parse_args(argv)
    sdk = a.build_tools
    try:
        predecessor = digest(a.previous_apk)
        need(predecessor == PREVIOUS_SHA, "wrong historical v0.0.2 APK")
        metadata(run(sdk / "aapt2", ["dump", "badging", a.previous_apk]), old=True)
        owner_cert(run(sdk / "apksigner", ["verify", "--print-certs", a.previous_apk]))
        metadata(run(sdk / "aapt2", ["dump", "badging", a.apk]))
        no_test_components(run(sdk / "aapt2", ["dump", "xmltree", a.apk, "--file", "AndroidManifest.xml"]))
        owner_cert(run(sdk / "apksigner", ["verify", "--print-certs", a.apk]))
        run(sdk / "zipalign", ["-c", "-P", "16", "4", a.apk])
        locations = archive(a.apk)
        sha = digest(a.apk)
        need(a.upgrade_report.stat().st_size < 1024 * 1024, "upgrade report exceeds 1 MiB")
        bind_evidence(json.loads(a.upgrade_report.read_text(encoding="utf-8")), sha, a.expected_source)
    except (OSError, ValueError, zipfile.BadZipFile, subprocess.SubprocessError) as error:
        print(f"Candidate rejected: {error}", file=sys.stderr)
        return 1
    print(json.dumps({"candidate_package_contract": "passed", "bound_upgrade_report": True,
                      "apk_sha256": sha, "source_commit": a.expected_source, "native_loads": locations,
                      "physical_cutover_verified": False, "permission_to_publish": False}, sort_keys=True))
    return 0

if __name__ == "__main__":
    sys.exit(main())

