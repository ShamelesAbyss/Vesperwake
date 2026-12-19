#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Qualify isolated EIDOLITH candidate debug APK packaging, not runtime."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import zipfile

from verify_eidolith_v003_candidate import (
    APK_MAX, CERT, CERT_LINE, FILM, FILM_BYTES, FILM_SHA, MACHINES,
    PKG, PKG_LINE, Rejected, digest, elf_loads, need, run,
)

APP = PKG + ".preview.eidolithcandidate"
VERSION = (APP, "2", "0.0.3-eidolith-candidate.dev")
LIBRARY = "libvesper_wsi.so"


def badging(output):
    need(PKG_LINE.findall(output) == [VERSION], "not the pinned candidate package/version")
    for key, value in [("minSdkVersion", "26"), ("targetSdkVersion", "35")]:
        need(re.findall(rf"^{key}:'([0-9]+)'", output, re.M) == [value], f"unexpected {key}")
    need(re.findall(r"^launchable-activity: name='([^']+)'", output, re.M)
         == [PKG + ".AwakeningActivity"], "not the normal cinematic launcher")
    need("application-debuggable" in output, "not the isolated debug variant")
    need(re.findall(r"^uses-permission(?:-sdk-\d+)?: name='([^']+)'", output, re.M)
         == [APP + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"], "unexpected permissions")


def manifest(output):
    need(not re.search(r"^\s*E: instrumentation\b|(?:android:|http://schemas.android.com/apk/res/android:)testOnly\(", output, re.M),
         "test component/attribute in candidate")
    lines = output.splitlines()
    node = re.compile(r"^(\s*)E: ([\w-]+)(?:\s|$)")
    attr = re.compile(r'^\s*A: (?:android:|http://schemas.android.com/apk/res/android:)'
                      r'(name|exported|permission|authorities|allowBackup|grantUriPermissions)\([^)]*\)=(.+)$')
    apps = [i for i, line in enumerate(lines) if (m := node.match(line)) and m[2] == "application"]
    need(len(apps) == 1, "expected exactly one application")
    start = apps[0]
    app_indent = len(lines[start]) - len(lines[start].lstrip())
    backup = []
    for line in lines[start + 1:]:
        if node.match(line):
            break
        a = attr.match(line)
        if a and a[1] == "allowBackup":
            backup.append(a[2])
    need(backup in (["false"], ["(type 0x12)0x0"]), "candidate must explicitly disable Android backups")
    expected = {
        ("activity", PKG + ".AwakeningActivity"): (True, None, None),
        ("activity", PKG + ".MainActivity"): (False, None, None),
        ("receiver", "androidx.profileinstaller.ProfileInstallReceiver"):
            (True, "android.permission.DUMP", None),
        ("provider", "androidx.startup.InitializationProvider"):
            (False, None, APP + ".androidx-startup"),
    }
    actual = set()
    component_types = {"activity", "activity-alias", "service", "receiver", "provider"}
    for i in range(start + 1, len(lines)):
        if lines[i].strip() and len(lines[i]) - len(lines[i].lstrip()) <= app_indent:
            break
        m = node.match(lines[i])
        if not m or m[2] not in component_types:
            continue
        depth = len(m[1])
        values = {}
        for line in lines[i+1:]:
            if line.strip() and len(line) - len(line.lstrip()) <= depth:
                break
            need(not re.match(r"^\s*E: (?:grant-uri-permission|path-permission)\b", line),
                 "unapproved provider URI permission")
            a = attr.match(line) if len(line) - len(line.lstrip()) == depth + 2 else None
            if a:
                need(a[1] not in values, "duplicate component attribute")
                values[a[1]] = a[2].split(" (Raw:", 1)[0].strip('"')
        key = (m[2], values.get("name"))
        need(key in expected and key not in actual, f"unexpected or duplicate manifest component: {key}")
        export, permission, authority = expected[key]
        need(values.get("exported") in (("true", "(type 0x12)0xffffffff") if export
                                       else ("false", "(type 0x12)0x0")) and
             values.get("permission") == permission and values.get("authorities") == authority and
             values.get("grantUriPermissions") in (None, "false", "(type 0x12)0x0"),
             f"invalid export, permission or authority: {key}")
        actual.add(key)
    need(all(("activity", PKG + "." + name) in actual for name in ("AwakeningActivity", "MainActivity")),
         "normal launcher or internal gameplay activity missing")


def apk_payload(apk, abi, strict_dual=False):
    need(apk.stat().st_size <= APK_MAX, "APK exceeds audit limit")
    libraries = {f"lib/{abi}/{LIBRARY}"}
    if strict_dual:
        libraries.add(f"lib/{abi}/libeidolith_angle.so")
    with zipfile.ZipFile(apk) as z:
        records = z.infolist()
        names = [r.filename for r in records]
        need(len(names) == len(set(names)), "duplicate ZIP member")
        need(all(not n.startswith("/") and "\\" not in n and ".." not in n.split("/") for n in names),
             "unsafe archive member")
        need(sum(r.file_size for r in records) <= 512 * 1024 * 1024, "unpacked audit limit")
        native = {n for n in names if not n.endswith("/") and
                  (n.startswith("lib/") or n.lower().endswith((".so", ".spv", ".spirv")))}
        need(native == libraries, f"unexpected native/shader set: {sorted(native)}")
        media = z.getinfo(FILM)
        need(media.file_size == FILM_BYTES and media.compress_type == zipfile.ZIP_STORED,
             "canonical film missing, resized or compressed")
        with z.open(media) as f:
            need(hashlib.file_digest(f, "sha256").hexdigest() == FILM_SHA, "canonical film changed")
        loads = {}
        for lib in sorted(libraries):
            shared = z.getinfo(lib)
            need(shared.file_size <= 32 * 1024 * 1024 and shared.compress_type == zipfile.ZIP_STORED,
                 "unexpected shared library size or compression")
            loads[lib] = elf_loads(z.read(lib), MACHINES[abi])
        return loads if strict_dual else loads[f"lib/{abi}/{LIBRARY}"]


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--build-tools", type=Path, required=True)
    p.add_argument("--abi", choices=sorted(MACHINES), required=True)
    p.add_argument("--expected-debug-certificate-sha256", required=True)
    p.add_argument("--expected-source", required=True)
    p.add_argument("--strict-dual", action="store_true")
    p.add_argument("apk", type=Path)
    a = p.parse_args()
    try:
        signer = a.expected_debug_certificate_sha256.lower()
        need(re.fullmatch(r"[a-f0-9]{64}", signer) is not None and signer != CERT,
             "a separate debug certificate is required")
        need(re.fullmatch(r"[a-f0-9]{40}", a.expected_source) is not None, "invalid checkout SHA")
        sdk = a.build_tools
        badging(run(sdk / "aapt2", ["dump", "badging", a.apk]))
        manifest(run(sdk / "aapt2", ["dump", "xmltree", a.apk, "--file", "AndroidManifest.xml"]))
        certs = CERT_LINE.findall(run(sdk / "apksigner", ["verify", "--print-certs", a.apk]))
        need([c.lower() for c in certs] == [signer], "not the expected debug signer")
        run(sdk / "zipalign", ["-c", "-P", "16", "4", a.apk])
        loads = apk_payload(a.apk, a.abi, a.strict_dual)
    except (OSError, ValueError, KeyError, zipfile.BadZipFile, subprocess.SubprocessError) as e:
        print(f"Candidate preview rejected: {e}", file=sys.stderr)
        return 1
    print(json.dumps({"package_contract": "passed", "scope": "strict-dual-debug-package-only" if a.strict_dual else "debug-package-only",
                      "runtime_verified": False, "physical_verified": False, "abi": a.abi,
                      "checkout_sha": a.expected_source, "apk_sha256": digest(a.apk),
                      "certificate_sha256": signer, "elf_loads": loads}, sort_keys=True))
    return 0


if __name__ == "__main__":
    sys.exit(main())
