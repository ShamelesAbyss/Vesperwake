#!/usr/bin/env python3
"""Offline SDK inspection for the standard disposable exploration debug pair only."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import zipfile

from verify_apk import CERT, PERMISSION, PKG, enforce, inspect_archive, inspect_text, run

TEST_PACKAGE = PKG + ".test"
RUNNER = PKG + ".GenesisSmoke"
ANY_PACKAGE = re.compile(r"^package: name='([^']+)'", re.M)
INSTRUMENTATION = re.compile(r"^    E: instrumentation\b[^\n]*\n((?:      A: [^\n]*\n)+)", re.M)
DN = re.compile(r"^Signer #\d+ certificate DN: ([^\r\n]+)$", re.M)


def debug_signer(signature):
    signers = CERT.findall(signature)
    names = DN.findall(signature)
    enforce(len(signers) == len(names) == 1, "each APK needs exactly one verified debug signer")
    enforce(any(part.strip() == "CN=Android Debug" for part in names[0].split(",")),
            "APK does not have the standard Android SDK debug certificate subject")
    return signers[0].lower()


def inspect_instrumentation(badging, manifest):
    enforce(ANY_PACKAGE.findall(badging) == [TEST_PACKAGE], "wrong instrumentation package")
    enforce("application-debuggable" in badging.splitlines(), "instrumentation APK is not debuggable")
    enforce(not PERMISSION.findall(badging), "unexpected instrumentation permission")
    enforce(not re.search(r"(?m)^ +E: (?:activity|activity-alias|receiver|service|provider)\b", manifest),
            "unexpected Android component bundled with instrumentation")
    blocks = INSTRUMENTATION.findall(manifest)
    enforce(len(blocks) == 1 and len(re.findall(r"(?m)^ +E: instrumentation\b", manifest)) == 1,
            "expected exactly one instrumentation declaration")
    for attr, expected in (("name", RUNNER), ("targetPackage", PKG)):
        found = re.findall(r'^      A: android:' + attr + r'\([^)]*\)="([^"]+)"', blocks[0], re.M)
        enforce(found == [expected], f"wrong instrumentation {attr}")
    return {"package": TEST_PACKAGE, "runner": RUNNER, "target_package": PKG, "debuggable": True}


def verify_pair(game, test, build_tools):
    aapt = build_tools / "aapt"
    signer = build_tools / "apksigner"

    def read(path):
        inspect_archive(path)
        return (run(aapt, "dump", "badging", path),
                run(aapt, "dump", "xmltree", path, "AndroidManifest.xml"),
                run(signer, "verify", "--print-certs", path))

    game_badging, game_manifest, game_sig = read(game)
    app = inspect_text(game_badging, game_manifest, game_sig, "debug")
    test_badging, test_manifest, test_sig = read(test)
    instrumentation = inspect_instrumentation(test_badging, test_manifest)
    certificate = debug_signer(game_sig)
    enforce(certificate == debug_signer(test_sig), "game and instrumentation debug signers differ")
    for path, record in ((game, app), (test, instrumentation)):
        with path.open("rb") as data:
            record["sha256"] = hashlib.file_digest(data, "sha256").hexdigest()
        record["bytes"] = path.stat().st_size
    return {"app": app, "instrumentation": instrumentation, "debug_certificate_sha256": certificate,
            "installation_verified_by_this_check": False}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("game", type=Path)
    parser.add_argument("test", type=Path)
    parser.add_argument("--build-tools", required=True, type=Path)
    args = parser.parse_args()
    try:
        print(json.dumps(verify_pair(args.game.absolute(), args.test.absolute(), args.build_tools),
                         indent=2, sort_keys=True))
    except (ValueError, OSError, subprocess.SubprocessError, zipfile.BadZipFile) as error:
        parser.exit(1, f"Exploration APK pair rejected: {error}\n")


if __name__ == "__main__":
    main()
