#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Package qualification only: owner Field renderer/counters need a device run."""
import argparse
import contextlib
import hashlib
import json
from pathlib import Path
import re
import struct
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile

from check_eidolith_field_alignment import verify as verify_segments

BASE = "com.shamelessabyss.vesperwake"
PACKAGE = BASE + ".preview.eidolith"
APP = BASE + ".eidolith.EidolithOwnerFieldApplication"
LAUNCHER = BASE + ".AwakeningActivity"
MAIN = BASE + ".MainActivity"
FILM = "vesperwake-opening-cinematic.mp4"
NATIVE = "lib/arm64-v8a/"
NS = "{http://schemas.android.com/apk/res/android}"


def require(ok, why):
    if not ok:
        raise ValueError(why)


def run(*args):
    return subprocess.check_output([str(a) for a in args], text=True, timeout=45)


def apk_manifest(xml):
    root = ET.fromstring(xml)
    require(root.tag == "manifest" and root.get("package") == PACKAGE and
            root.get(NS + "versionName") == "0.2.0-eidolith-field.dev", "Incorrect owner Field identity")
    require(not root.get(NS + "sharedUserId") and root.find("instrumentation") is None
            and root.find("queries") is None, "APK role or inquiry scope expanded")
    permissions = list(n.get(NS + "name") for n in root if n.tag.startswith("uses-permission"))
    require(set(permissions) <= {PACKAGE + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"}, "Unexpected permission")
    app = root.find("application")
    require(app is not None and app.get(NS + "name") == APP and
            app.get(NS + "allowBackup") == "false" and app.get(NS + "debuggable") == "true" and
            app.get(NS + "testOnly", "false") == "false", "Wrong application or install mode")
    primary, main = [], []
    for c in app:
        if c.tag not in {"activity", "activity-alias", "provider", "receiver", "service"}:
            continue
        name = c.get(NS + "name")
        exported = c.get(NS + "exported", "false") == "true"
        filters = c.findall("intent-filter")
        if c.tag == "activity" and name == LAUNCHER:
            require(exported and len(filters) == 1 and
                    [a.get(NS + "name") for a in filters[0].findall("action")] ==
                    ["android.intent.action.MAIN"] and
                    [a.get(NS + "name") for a in filters[0].findall("category")] ==
                    ["android.intent.category.LAUNCHER"] and filters[0].find("data") is None,
                    "Launcher not owner-intent-free")
            primary.append(name)
        elif c.tag == "activity" and name == MAIN:
            require(not exported and not filters and c.get(NS + "launchMode", "standard")
                    in {"standard", "0", "0x0", "0x00000000"},
                    "World/token entry must stay internal and must not reuse another Field task")
            main.append(name)
        elif exported:
            require(c.tag == "receiver" and name == "androidx.profileinstaller.ProfileInstallReceiver"
                    and c.get(NS + "permission") == "android.permission.DUMP", "New exported component")
    require(primary == [LAUNCHER] and main == [MAIN], "Missing exact launcher and Field route")


def validate_signer(cert, expected):
    production = "4a7206a2417cbe0369b512351d5523f12bd4766003e2646587770a4438b3b47f"
    require(re.fullmatch(r"[0-9a-f]{64}", expected) and expected != production,
            "Expected a pinned debug signer, never the production identity")
    signers = re.findall(r"^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-f]{64})$", cert, re.M)
    domains = re.findall(r"^Signer #[0-9]+ certificate DN: (.+)$", cert, re.M)
    require(signers == [expected] and len(domains) == 1 and
            re.search(r"(?:^|,\s*)CN=Android Debug(?:,|$)", domains[0]) and
            re.search(r"^Verified using v2 scheme \(APK Signature Scheme v2\): true$", cert, re.M),
            "APK signer/scheme differs from the pinned debug identity")
    return signers[0]


def validate_cinematic(apk, names, expected):
    require([n for n in names if n.startswith("assets/") and n.endswith(".mp4")] == ["assets/" + FILM],
            "Expected exactly the canonical cinematic")
    with apk.open("assets/" + FILM) as film:
        fsha = hashlib.file_digest(film, "sha256").hexdigest()
    require(fsha == expected and
            apk.getinfo("assets/" + FILM).compress_type == zipfile.ZIP_STORED,
            "Cinematic bytes differ or no longer stream uncompressed")
    return fsha


def verify(args):
    read = args.route_manifest.read_bytes()
    info = json.loads(read)
    route = hashlib.sha256(read).hexdigest()
    rev = args.expected_revision
    require(info.get("schema") == "vesperwake-eidolith-owner-route-v1" and
            re.fullmatch(r"[0-9a-f]{40}", rev) and rev == info.get("source_revision"),
            "Unexpected APK provenance source")
    require((json.dumps(info, ensure_ascii=True, sort_keys=True,
                         separators=(",", ":")) + "\n").encode("ascii") == read,
            "Noncanonical owner source manifest")
    apk_manifest(run(args.apkanalyzer, "manifest", "print", args.apk))
    cert = run(args.apksigner, "verify", "--verbose", "--print-certs", args.apk)
    signer = validate_signer(cert, args.expected_debug_certificate_sha256)
    run(args.zipalign, "-c", "-P", "16", "4", args.apk)
    with contextlib.redirect_stdout(sys.stderr):
        verify_segments(args.apk, args.readelf)
    with zipfile.ZipFile(args.apk) as apk:
        names = apk.namelist()
        require(len(names) == len(set(names)) and apk.testzip() is None, "APK ZIP integrity failed")
        fsha = validate_cinematic(apk, names, info["source_files"]["assets/cinematics/" + FILM]["sha256"])
        libs = [p for p in names if p.startswith("lib/") and p.endswith(".so")]
        require({NATIVE + "libvesper_wsi.so", NATIVE + "libvesper_eidolith_lab.so"} <= set(libs)
                <= {NATIVE + "libvesper_wsi.so", NATIVE + "libvesper_eidolith_lab.so",
                    NATIVE + "libc++_shared.so"}, "Unexpected native library set or ABI")
        for lib in libs:
            data = apk.read(lib)
            require(data[:6] == b"\x7fELF\x02\x01" and struct.unpack_from("<HH", data, 16) == (3, 183),
                    "Expected ARM64 ELF libraries")
        wsi = apk.read(NATIVE + "libvesper_wsi.so")
        prefix = "Java_com_shamelessabyss_vesperwake_eidolith_EidolithFieldNativeTerrain_"
        for suffix in ("nativeOpen", "nativeSubmit", "nativePoll", "nativeTake", "nativeClose", "nativeQuarantine"):
            require((prefix + suffix).encode() + b"\0" in wsi, f"Expected exact Field JNI symbol: {suffix}")
        dexes = [apk.read(p) for p in names if re.fullmatch(r"classes(?:[0-9]+)?\.dex", p)]
        for marker in (rev, route, "EIDOLITH_FIELD_NOADB_LOCAL_PANEL_V1"):
            require(any(marker.encode() + b"\0" in content for content in dexes),
                    f"Owner route or provenance missing from compiled APK: {marker}")
    with args.apk.open("rb") as f:
        app_sha = hashlib.file_digest(f, "sha256").hexdigest()
    return {
        "abi": "arm64-v8a", "package": PACKAGE, "launcher": LAUNCHER,
        "source_revision": rev, "route_sha256": route, "apk_sha256": app_sha,
        "debug_certificate_sha256": signer, "cinematic_sha256": fsha,
        "qualified": "owner-debug-packaging-only-no-renderer-or-runtime-claim",
    }


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    for name in ("apkanalyzer", "apksigner", "zipalign", "readelf", "route-manifest"):
        ap.add_argument("--" + name, type=Path, required=True)
    ap.add_argument("--expected-revision", required=True)
    ap.add_argument("--expected-debug-certificate-sha256", required=True)
    ap.add_argument("apk", type=Path)
    print(json.dumps(verify(ap.parse_args()), sort_keys=True))


if __name__ == "__main__":
    main()
