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
    need(not re.search(r"^\s*E: instrumentation\b|android:testOnly\(", output, re.M),
         "test component/attribute in candidate")
    activity = None
    exports = {}
    for line in output.splitlines():
        if re.match(r"^\s*E: ", line):
            activity = {} if re.match(r"^\s*E: activity\b", line) else None
        elif activity is not None:
            match = re.match(r'^\s*A: (?:android:|http://schemas.android.com/apk/res/android:)(name|exported)\([^)]*\)=(.+)$', line)
            if match:
                activity[match[1]] = match[2].split(" (Raw:", 1)[0].strip('"')
                if {"name", "exported"} == activity.keys():
                    need(activity["name"] not in exports, "duplicate activity")
                    exports[activity["name"]] = activity["exported"]
                    activity = None
    need(set(exports) == {PKG + ".AwakeningActivity", PKG + ".MainActivity"}, "unexpected activities")
    need(exports[PKG + ".AwakeningActivity"] in ("(type 0x12)0xffffffff", "true")
         and exports[PKG + ".MainActivity"] in ("(type 0x12)0x0", "false"),
         "incorrect activity export boundaries")


def apk_payload(apk, abi):
    need(apk.stat().st_size <= APK_MAX, "APK exceeds audit limit")
    lib = f"lib/{abi}/{LIBRARY}"
    with zipfile.ZipFile(apk) as z:
        records = z.infolist()
        names = [r.filename for r in records]
        need(len(names) == len(set(names)), "duplicate ZIP member")
        need(all(not n.startswith("/") and "\\" not in n and ".." not in n.split("/") for n in names),
             "unsafe archive member")
        need(sum(r.file_size for r in records) <= 512 * 1024 * 1024, "unpacked audit limit")
        native = {n for n in names if not n.endswith("/") and
                  (n.startswith("lib/") or n.lower().endswith((".so", ".spv", ".spirv")))}
        need(native == {lib}, f"unexpected native/shader set: {sorted(native)}")
        media = z.getinfo(FILM)
        need(media.file_size == FILM_BYTES and media.compress_type == zipfile.ZIP_STORED,
             "canonical film missing, resized or compressed")
        with z.open(media) as f:
            need(hashlib.file_digest(f, "sha256").hexdigest() == FILM_SHA, "canonical film changed")
        shared = z.getinfo(lib)
        need(shared.file_size <= 32 * 1024 * 1024 and shared.compress_type == zipfile.ZIP_STORED,
             "unexpected shared library size or compression")
        return elf_loads(z.read(lib), MACHINES[abi])


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--build-tools", type=Path, required=True)
    p.add_argument("--abi", choices=sorted(MACHINES), required=True)
    p.add_argument("--expected-debug-certificate-sha256", required=True)
    p.add_argument("--expected-source", required=True)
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
        loads = apk_payload(a.apk, a.abi)
    except (OSError, ValueError, KeyError, zipfile.BadZipFile, subprocess.SubprocessError) as e:
        print(f"Candidate preview rejected: {e}", file=sys.stderr)
        return 1
    print(json.dumps({"package_contract": "passed", "scope": "debug-package-only",
                      "runtime_verified": False, "physical_verified": False, "abi": a.abi,
                      "checkout_sha": a.expected_source, "apk_sha256": digest(a.apk),
                      "certificate_sha256": signer, "elf_loads": loads}, sort_keys=True))
    return 0


if __name__ == "__main__":
    sys.exit(main())
