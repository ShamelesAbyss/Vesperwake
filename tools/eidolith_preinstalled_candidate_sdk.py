#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Fail closed before build on a host without the exact preinstalled SDK."""
import hashlib
import os
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET
import zipfile

# SHA-1 identity from independent Google repository metadata.
SDK_LICENSE = "efa68a6b3c661d18699d5c026771d5911cdc2f83"
# Google's Flutter license test identifies this as the stable SDK record.
# Admit only the pin observed on this exact GitHub-provisioned image, with
# exact raw registered bytes and preexisting matching stable record.
PROVIDER_IMAGE = ("ubuntu24", "20261129.29.1")
PROVIDER_STABLE = ("24333f8a63b6825ea9c5514f83c2829b004d1fee", 16960)

PINS = {
    "platforms;android-35": ("2", ("android.jar",)),
    "build-tools;35.0.0": ("35.0.0", ("aapt2", "apksigner", "zipalign")),
    "ndk;27.3.13750724": ("27.3.13750724", ("toolchains/llvm/prebuilt/linux-x86_64/bin/clang",)),
    "cmake;3.31.5": ("3.31.5", ("bin/cmake", "bin/ninja")),
}

def require(condition, why):
    if not condition:
        raise ValueError(why)

def within(root, p):
    p = p.resolve(strict=True)
    require(p.is_relative_to(root), "file lies outside the registered SDK")
    return p

def provider_image(env):
    if (env.get("GITHUB_ACTIONS") != "true" or env.get("RUNNER_ENVIRONMENT") != "github-hosted" or
            env.get("GITHUB_REPOSITORY") != "ShamelesAbyss/Vesperwake" or
            env.get("GITHUB_REF") not in ("refs/heads/engine/eidolith-candidate-arm64-package-staging",
                                          "refs/heads/qa/eidolith-dual-native-link",
                                          "refs/heads/qa/eidolith-vulkan-angle-fold-package",
                                          "refs/heads/qa/eidolith-fold-angle-status")):
        return None
    return env.get("ImageOS"), env.get("ImageVersion")


def require_existing_license(key, installed_text, record_values, image=None):
    # Google's official XML text ends in exactly one LF. A provider serializer
    # may omit that last LF only. All other bytes must match the pinned terms.
    # This does not teach sdkmanager to accept anything. The independently
    # pinned canonical acceptance hash must already be recorded at this SDK.
    canonical_present = SDK_LICENSE in record_values
    if not installed_text:
        require(canonical_present, key + ": exact license record not present (local text omitted)")
        return
    raw = installed_text.encode("utf-8")
    raw_sha = hashlib.sha1(raw).hexdigest()
    lf_sha = hashlib.sha1(raw + b"\n").hexdigest() if not raw.endswith(b"\n") else raw_sha
    evidence = (f"local_text_sha1={raw_sha}, local_utf8_bytes={len(raw)}, "
                f"terminal_lf_sha1={lf_sha}, canonical_record_present={canonical_present}, "
                f"raw_hash_record_present={raw_sha in record_values}")
    if (image == PROVIDER_IMAGE and key in PINS and
            (raw_sha, len(raw)) == PROVIDER_STABLE):
        require(raw_sha in record_values,
                key + ": exact preinstalled provider license record not present (" + evidence + ")")
        return "provider-exact-stable"
    require(raw_sha == SDK_LICENSE or lf_sha == SDK_LICENSE,
            key + ": conflicting registered license text (" + evidence + ")")
    require(canonical_present, key + ": exact license record not present (" + evidence + ")")


def check(sdk):
    sdk = sdk.resolve(strict=True)
    existing = {}
    for key, (rev, needed) in PINS.items():
        directory = within(sdk, sdk.joinpath(*key.split(";")))
        meta = within(sdk, directory / "package.xml")
        require(meta.stat().st_size <= 512 * 1024, key + ": package metadata too large")
        data = meta.read_bytes()
        require(b"<!DOCTYPE" not in data.upper(), key + ": unsupported package metadata")
        doc = ET.fromstring(data)
        entries = doc.findall("localPackage")
        require(len(entries) == 1 and entries[0].get("path") == key, key + ": wrong registration")
        reg = entries[0]
        parts = reg.find("revision")
        require(parts is not None and parts.find("preview") is None, key + ": missing or preview revision")
        ver = ".".join(p.text or "" for p in parts if p.tag in ("major", "minor", "micro"))
        require(ver == rev or (rev == "2" and ver in ("2.0", "2.0.0")),
                key + ": incorrect package revision")
        use = reg.findall("uses-license")
        # Each exact package maps to the stable SDK license in independent
        # Google metadata; generated package.xml can remap the local text ID.
        lic_ref = use[0].get("ref", "") if len(use) == 1 else ""
        require(lic_ref == "android-sdk-license" or
                re.fullmatch(r"license-[a-fA-F0-9]{8}", lic_ref) is not None,
                key + ": no registered stable license reference")
        lic_docs = [e for e in doc.findall("license") if e.get("id") == lic_ref and e.get("type") == "text"]
        require(len(lic_docs) == 1, key + ": no registered license entry")
        installed_text = lic_docs[0].text
        try:
            record = within(sdk, sdk / "licenses" / "android-sdk-license")
            require(record.stat().st_size <= 32 * 1024, key + ": invalid record")
            record_values = record.read_text().splitlines()
        except FileNotFoundError:
            record_values = []  # still report digest/membership on failure without writing anything
        admission = require_existing_license(key, installed_text, record_values,
                                              provider_image(os.environ))
        if admission:
            print("EIDOLITH_PREINSTALLED_PROVIDER_STABLE_LICENSE:", key, admission,
                  PROVIDER_STABLE[0], "/".join(PROVIDER_IMAGE))
        for rel in needed:
            p = within(sdk, directory / rel)
            require(p.is_file(), key + ": missing registered payload")
            if rel == "android.jar":
                with zipfile.ZipFile(p) as z:
                    require(z.namelist().count("resources.arsc") == 1, "platform jar lacks its resource table")
            else:
                require(os.access(p, os.X_OK), key + ": package executable unavailable")
            with p.open("rb") as f:
                existing[key + "/" + rel] = hashlib.file_digest(f, "sha256").hexdigest()
    return existing

if __name__ == "__main__":
    try:
        home = os.environ.get("ANDROID_HOME")
        require(home is not None and Path(home).is_absolute(), "ANDROID_HOME not set absolutely")
        require(os.environ.get("ANDROID_SDK_ROOT", home) == home, "SDK roots disagree")
        for p, digest in sorted(check(Path(home)).items()):
            print(digest, p)
    except (OSError, ValueError, ET.ParseError, zipfile.BadZipFile) as e:
        print(f"EIDOLITH_PREINSTALLED_SDK_NONPASS: {e}", file=sys.stderr)
        sys.exit(1)
