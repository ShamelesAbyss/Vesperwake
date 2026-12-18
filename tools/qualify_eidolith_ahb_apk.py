#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Verify isolated debug AHB APKs and absence of AHB JNI in stock/Genesis APKs."""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET
from zipfile import ZipFile

PREFIX = "com.shamelessabyss.vesperwake"
LAB = PREFIX + ".eidolithstratalab"
TEST = LAB + ".test"
RUNNER = PREFIX + ".eidolith.EidolithStrataFixtureSmoke"
NS = "{http://schemas.android.com/apk/res/android}"
BRIDGE = b"EidolithAhbBridge"
SYMBOL = b"Java_com_shamelessabyss_vesperwake_eidolith_EidolithAhbBridge_nativeBegin"
TERRAIN_SYMBOL = SYMBOL + b"Terrain"
PASS = b"EIDOLITH_ANDROID_AHB_PASS:"
TERRAIN_PASS = b"EIDOLITH_ANDROID_TERRAIN_COPY_PASS:"

def need(ok, reason):
    if not ok:
        raise ValueError(reason)

def command(*args):
    return subprocess.run([str(arg) for arg in args], check=True, timeout=30,
                          stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True).stdout

def digest(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

def manifest(tool, path, package):
    root = ET.fromstring(command(tool, "manifest", "print", path))
    need(root.tag == "manifest" and root.get("package") == package,
         f"{path.name}: unexpected package")
    return root

def members(path):
    with ZipFile(path) as apk:
        entries = apk.infolist()
        counts = Counter(e.filename for e in entries)
        need(all(count == 1 for count in counts.values()), "Duplicate APK ZIP entries")
        for entry in entries:
            if re.fullmatch(r"classes(?:[0-9]+)?\.dex|AndroidManifest\.xml|lib/.+\.so", entry.filename):
                need(entry.file_size <= 64 << 20, f"{path.name}: oversized executable ZIP entry")
                yield entry.filename, apk.read(entry)

def disabled(tool, path, package):
    root = manifest(tool, path, package)
    need(root.find("instrumentation") is None, f"{path.name}: unexpected instrumentation")
    for name, payload in members(path):
        need(not any(marker in payload for marker in (BRIDGE, SYMBOL, PASS, TERRAIN_PASS)) and
             BRIDGE.decode().encode("utf-16-le") not in payload and
             not name.endswith(("libvesper_wsi.so", "libvesper_eidolith_lab.so")),
             f"{path.name}: AHB/Strata material in {name}")

def debug_signer(signer, path):
    out = command(signer, "verify", "--verbose", "--print-certs", path)
    fingerprints = re.findall(r"^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-f]{64})$", out, re.M)
    names = re.findall(r"^Signer #[0-9]+ certificate DN: (.+)$", out, re.M)
    need(len(fingerprints) == len(names) == 1 and
         re.search(r"(?:^|,\s*)CN=Android Debug(?:,|$)", names[0]),
         f"{path.name}: expected one debug signer")
    return fingerprints[0]

def enabled(tool, signer, abi, app, test):
    a = manifest(tool, app, LAB)
    t = manifest(tool, test, TEST)
    need(a.find("application") is not None and
         a.find("application").get(NS + "debuggable") == "true", "Lab app is not debuggable")
    tests = t.findall("instrumentation")
    need(len(tests) == 1 and tests[0].get(NS + "targetPackage") == LAB and
         tests[0].get(NS + "name") == RUNNER, "Unexpected runner or instrumented package")
    allowed = {f"lib/{abi}/libvesper_wsi.so", f"lib/{abi}/libvesper_eidolith_lab.so"}
    libraries = {name: data for name, data in members(app) if name.startswith("lib/")}
    need(set(libraries) == allowed, "Unexpected native ABI or lab library set")
    wsi = libraries[f"lib/{abi}/libvesper_wsi.so"]
    need(all(marker + bytes([0]) in wsi for marker in (SYMBOL, TERRAIN_SYMBOL)), "Missing exact AHB JNI symbols")
    dex = [data for name, data in members(test) if name.endswith(".dex")]
    need(all(any(marker in data for data in dex) for marker in (PASS, TERRAIN_PASS)),
         "Missing sentinel or terrain runtime assertion")
    cert = debug_signer(signer, app)
    need(cert == debug_signer(signer, test), "App and instrumentation debug certificates differ")
    return {"abi": abi, "package": LAB, "test_package": TEST, "runner": RUNNER,
            "app_sha256": digest(app), "test_sha256": digest(test), "debug_cert_sha256": cert,
            "qualified": "isolated-build-and-debug-signatures-only"}

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apkanalyzer", required=True, type=Path)
    sub = p.add_subparsers(dest="mode", required=True)
    off = sub.add_parser("disabled")
    off.add_argument("apk", type=Path)
    off.add_argument("--package", choices=[PREFIX, PREFIX + ".preview.genesis"], required=True)
    on = sub.add_parser("enabled")
    on.add_argument("--apksigner", required=True, type=Path)
    on.add_argument("--abi", choices=["x86_64", "arm64-v8a"], required=True)
    on.add_argument("app", type=Path)
    on.add_argument("test", type=Path)
    a = p.parse_args()
    try:
        if a.mode == "disabled":
            disabled(a.apkanalyzer, a.apk, a.package)
            print(f"EIDOLITH_AHB_EXCLUSION_PASS: {a.package}")
        else:
            print(json.dumps(enabled(a.apkanalyzer, a.apksigner, a.abi, a.app, a.test), sort_keys=True))
    except (OSError, ValueError, ET.ParseError, subprocess.SubprocessError) as error:
        p.exit(1, f"EIDOLITH_AHB_PACKAGING_FAIL: {error}\n")

if __name__ == "__main__":
    main()
