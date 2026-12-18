#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Fail-closed packaging gate for the standalone no-ADB EIDOLITH interop preview."""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import re
import struct
import subprocess
import xml.etree.ElementTree as ET
import zipfile

BASE = "com.shamelessabyss.vesperwake"
PACKAGE = BASE + ".preview.interop"
DEFAULT_LAUNCHER = BASE + ".eidolith.EidolithInteropActivity"
NS = "{http://schemas.android.com/apk/res/android}"
GUARDED = ("androidx.profileinstaller.ProfileInstallReceiver", "android.permission.DUMP")
ARCH = "arm64-v8a"
NEW_FLAGS = (b"EidolithAhbBridge", b"EidolithInteropActivity", b"EidolithFieldNativeTerrain")


def require(condition, meaning):
    if not condition:
        raise ValueError(meaning)

def command(*argv):
    return subprocess.run([str(arg) for arg in argv], check=True, capture_output=True,
                          text=True, timeout=45).stdout

def read_xml(apkanalyzer, path):
    root = ET.fromstring(command(apkanalyzer, "manifest", "print", path))
    require(root.tag == "manifest", "APK does not contain one normal XML manifest")
    return root

def app_sha(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

def fqmn(package, name):
    if not name or name[0] == "." or "." not in name:
        return package + ("." if name and name[0] != "." else "") + name
    return name

def manifest_launcher(root, expected_launcher):
    require(root.get("package") == PACKAGE and root.get(NS + "versionName") == "0.2.0-eidolith-interop.dev",
            "Unsafe package or stale profile")
    require(root.find("instrumentation") is None, "Standalone APK must not be instrumentation")
    require(root.get(NS + "sharedUserId") is None, "Shared UID is forbidden")
    require(root.find("queries") is None, "Preview has no package discovery requirement")
    uses = {node.get(NS + "name") for node in root
            if node.tag == "uses-permission" or node.tag.startswith("uses-permission-sdk-")}
    require(uses <= {PACKAGE + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"},
            "Unexpected platform permission (internet, storage, etc.)")
    apps = root.findall("application")
    require(len(apps) == 1, "Expected one Android application")
    app = apps[0]
    require(app.get(NS + "debuggable") == "true" and app.get(NS + "testOnly", "false") == "false",
            "Expected a normal-install debug APK, not test-only or production")
    require(app.get(NS + "enabled", "true") == "true" and
            app.get(NS + "usesCleartextTraffic", "false") != "true" and app.get(NS + "allowBackup") == "false",
            "Invalid standalone application flags")
    require(root.find("uses-sdk") is not None and
            int(root.find("uses-sdk").get(NS + "targetSdkVersion", "0")) >= 35, "Stale Android target")

    launchers = []
    for item in app:
        if item.tag not in {"activity", "activity-alias", "receiver", "service", "provider"}:
            continue
        name = fqmn(PACKAGE, item.get(NS + "name", ""))
        exported = item.get(NS + "exported", "false") == "true"
        is_launcher = False
        for f in item.findall("intent-filter"):
            actions = {a.get(NS + "name") for a in f.findall("action")}
            categories = {c.get(NS + "name") for c in f.findall("category")}
            if "android.intent.action.MAIN" in actions and "android.intent.category.LAUNCHER" in categories:
                require(item.tag == "activity" and exported and item.get(NS + "enabled", "true") == "true"
                        and actions == {"android.intent.action.MAIN"} and categories == {"android.intent.category.LAUNCHER"}
                        and f.find("data") is None, "Launcher must be an enabled plain activity")
                is_launcher = True
                launchers.append(name)
        require(name not in {BASE + ".AwakeningActivity", BASE + ".MainActivity"},
                "Standalone app must not expose stock game activities")
        if is_launcher:
            require(len(item.findall("intent-filter")) == 1, "Diagnostic launcher exposes additional intent filters")
        if exported:
            require((is_launcher and name == expected_launcher) or
                    (item.tag == "receiver" and (name, item.get(NS + "permission")) == GUARDED),
                    f"Unapproved exported component: {name}")
    require(launchers == [expected_launcher], "Expected exactly the isolated diagnostic launcher")
    return sorted(uses)

def zip_parts(path, must_be_native=False):
    with zipfile.ZipFile(path) as apk:
        rows = apk.infolist()
        require(all(count == 1 for count in Counter(item.filename for item in rows).values()), "Duplicate ZIP member")
        require(all(item.file_size <= 128 << 20 for item in rows), "Oversized ZIP entry")
        require(sum(item.file_size for item in rows) <= 160 << 20, "Oversized APK contents")
        require(apk.testzip() is None, "APK ZIP checksum failed")
        if must_be_native:
            require(not any(i.filename.startswith("assets/") and i.filename.endswith(".mp4") for i in rows),
                    "Standalone interop check must not pack the Vesperwake cinematic")
        libraries, dex = {}, []
        for i in rows:
            if re.fullmatch(r"lib/[^/]+/[^/]+\.so", i.filename):
                libraries[i.filename] = apk.read(i)
            elif re.fullmatch(r"classes(?:[0-9]+)?\.dex", i.filename):
                dex.append(apk.read(i))
        require(bool(dex), "No DEX in APK")
        if must_be_native:
            require(bool(libraries) and all(k.startswith(f"lib/{ARCH}/") for k in libraries),
                    "Missing ARM64 or unexpected ABI in standalone APK")
            require(all(b[:6] == b'\x7fELF\x02\x01' and len(b) >= 64 and
                        struct.unpack_from("<HH", b, 16) == (3, 183) for b in libraries.values()),
                    "APK contains a non-AArch64 ELF64 shared library")
        return libraries, dex

def verify_debug(apksigner, path):
    out = command(apksigner, "verify", "--verbose", "--print-certs", path)
    signers = re.findall(r"^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-f]{64})$", out, re.M)
    domains = re.findall(r"^Signer #[0-9]+ certificate DN: (.+)$", out, re.M)
    require(len(signers) == len(domains) == 1 and
            re.search(r"(?:^|,\s*)CN=Android Debug(?:,|$)", domains[0]) and
            re.search(r"^Verified using v2 scheme \(APK Signature Scheme v2\): true$", out, re.M),
            "Expected one verified v2 Android Debug signer")
    return signers[0]

def verify_standalone(path, apkanalyzer, apksigner, launcher, library, symbol):
    permissions = manifest_launcher(read_xml(apkanalyzer, path), launcher)
    libraries, dex = zip_parts(path, True)
    required = {library, f"lib/{ARCH}/libvesper_eidolith_lab.so"}
    require(required <= set(libraries) <= required | {f"lib/{ARCH}/libc++_shared.so"},
            f"Standalone APK unexpected diagnostic native libraries (required {sorted(required)})")
    for marker in symbol:
        require(marker.encode() + bytes([0]) in libraries[library], "Missing expected exact native endpoint")
    require(any(launcher.replace(".", "/").encode() in entry or
                launcher.encode() in entry for entry in dex), "Launcher class absent from DEX")
    return dict(package=PACKAGE, abi=ARCH, launcher=launcher, native_libraries=sorted(libraries),
                app_sha256=app_sha(path), debug_certificate_sha256=verify_debug(apksigner, path),
                requested_permissions=permissions, bytes=path.stat().st_size,
                qualified="standalone-debug-packaging-only-no-runtime-claim")

def verify_excluded(path, apkanalyzer, package):
    root = read_xml(apkanalyzer, path)
    require(root.get("package") == package, "Ordinary APK contains the diagnostic application identity")
    app = root.find("application")
    require(app is not None and all("EidolithInterop" not in node.get(NS + "name", "")
                for node in app), "Ordinary manifest includes interop components")
    libs, dex = zip_parts(path)
    require(not any(k.endswith(("/libvesper_wsi.so", "/libvesper_eidolith_lab.so",
                                "/libvesper_eidolith_interop.so", "/libvesper_eidolith_field.so")) for k in libs),
            "Experimental engine library packaged in ordinary APK")
    require(not any(mark in entry for mark in NEW_FLAGS for entry in dex),
            "Standalone native/launcher code leaked to an ordinary APK")
    print(f"EIDOLITH_INTEROP_EXCLUSION_PASS: {package}")

def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--apkanalyzer", type=Path, required=True)
    sub = ap.add_subparsers(dest="mode", required=True)
    on = sub.add_parser("standalone")
    on.add_argument("--apksigner", required=True, type=Path)
    on.add_argument("--launcher", default=DEFAULT_LAUNCHER)
    on.add_argument("--native-library", required=True)
    on.add_argument("--native-symbol", required=True, action="append")
    on.add_argument("apk", type=Path)
    off = sub.add_parser("excluded")
    off.add_argument("--package", required=True, choices=[BASE, BASE + ".preview.genesis"])
    off.add_argument("apk", type=Path)
    args = ap.parse_args()
    try:
        if args.mode == "standalone":
            require(re.fullmatch(r"lib/arm64-v8a/lib[a-zA-Z0-9_]+\.so", args.native_library),
                    "Unexpected standalone native library option")
            print(json.dumps(verify_standalone(args.apk, args.apkanalyzer, args.apksigner,
                                              args.launcher, args.native_library, args.native_symbol), sort_keys=True))
        else:
            verify_excluded(args.apk, args.apkanalyzer, args.package)
    except (ValueError, OSError, ET.ParseError, subprocess.SubprocessError, zipfile.BadZipFile) as exc:
        ap.exit(1, f"EIDOLITH_INTEROP_PACKAGING_FAIL: {exc}\n")

if __name__ == "__main__":
    main()
