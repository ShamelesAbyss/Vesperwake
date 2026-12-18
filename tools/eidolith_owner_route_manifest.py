#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Pin all source inputs for the isolated EIDOLITH owner Field APK.

Call from a fresh checkout before shader/atlas preparation or Gradle tasks.
The canonical ASCII JSON plus one LF is hashed directly for vesperOwnerRouteSha256.
Passing a SHA on the CLI does not establish release provenance by itself.
"""
import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import subprocess

ROUTE = "app/src/main/java/com/shamelessabyss/vesperwake/"
LAB = "app/src/eidolithStrataLab/java/com/shamelessabyss/vesperwake/eidolith/"
REQUIRED = {
    "app/build.gradle.kts", "app/src/main/AndroidManifest.xml",
    "app/src/eidolithStrataLab/AndroidManifest.xml", "app/src/main/cpp/CMakeLists.txt",
    "assets/cinematics/vesperwake-opening-cinematic.mp4",
    *(ROUTE + p for p in (
        "AwakeningActivity.kt", "MainActivity.kt", "TerrainSpritePainter.kt",
        "EidolithFieldChunkBinding.kt", "EidolithOwnerFieldRoute.kt",
        "EidolithOwnerFieldStorage.kt", "EidolithOwnerFieldTrialPanel.kt",
        "EidolithOwnerFieldReport.kt", "EidolithOwnerFieldWindowMetrics.kt")),
    *(LAB + p for p in ("EidolithOwnerFieldApplication.kt", "EidolithFieldNativeTerrain.kt")),
    "tools/eidolith_owner_route_manifest.py", "tools/check_eidolith_field_alignment.py",
    "tools/qualify_eidolith_owner_field_apk.py",
}
OBJECT_ID = re.compile(r"^[0-9a-f]{40}$")


def git(root, *args):
    return subprocess.run(["git", "-C", str(root), *args], capture_output=True,
                          check=True, timeout=60).stdout


def hash_paths(root, revision):
    """Match all tracked worktree files against raw Git blob identity and SHA256."""
    paths = {}
    for entry in git(root, "ls-tree", "-rz", "--full-tree", revision).split(b"\x00"):
        if not entry:
            continue
        info, raw = entry.split(b"\t", 1)
        mode, kind, oid = info.decode("ascii").split(" ")
        name = raw.decode("utf-8", errors="strict")
        p = PurePosixPath(name)
        if (p.is_absolute() or p.as_posix() != name or
                any(x in (".", "..", ".git") for x in p.parts) or "\\" in name or
                kind != "blob" or mode not in {"100644", "100755"} or
                not OBJECT_ID.fullmatch(oid)):
            raise ValueError(f"Excluded source tree feature at {name!r}")
        work = root.joinpath(*p.parts)
        if work.resolve() != work or not work.is_file():
            raise ValueError(f"Missing or indirect tracked source: {name!r}")
        modern, blob = hashlib.sha256(), hashlib.sha1()
        length = work.stat().st_size
        blob.update(f"blob {length}\0".encode("ascii"))
        actual = 0
        with work.open("rb") as f:
            for block in iter(lambda: f.read(1024 * 1024), b""):
                actual += len(block)
                modern.update(block)
                blob.update(block)
        if actual != length or blob.hexdigest() != oid:
            raise ValueError(f"Worktree bytes differ from {revision} at {name!r}")
        paths[name] = {"bytes": actual, "mode": mode, "sha256": modern.hexdigest()}
    missing = sorted(REQUIRED - paths.keys())
    if missing:
        raise ValueError(f"Missing owner lane routes: {missing}")
    return paths


def generate(root, exact_revision, expected_feature=None):
    if not OBJECT_ID.fullmatch(exact_revision):
        raise ValueError("Expected full lowercase checkout commit SHA")
    current = git(root, "rev-parse", "--verify", "HEAD^{commit}").decode().strip()
    if current != exact_revision:
        raise ValueError("HEAD does not match exact CI checkout commit")
    if expected_feature is not None:
        if not OBJECT_ID.fullmatch(expected_feature):
            raise ValueError("Expected full lowercase feature commit SHA")
        git(root, "merge-base", "--is-ancestor", expected_feature, exact_revision)
    if git(root, "status", "--porcelain=v1", "--untracked-files=all", "--ignored=matching"):
        raise ValueError("Owner Field provenance requires a pristine checkout before generated inputs")
    tree = git(root, "rev-parse", f"{exact_revision}^{{tree}}").decode().strip()
    value = {
        "schema": "vesperwake-eidolith-owner-route-v1",
        "source_revision": current,
        "feature_revision": expected_feature or current,
        "tree_oid": tree,
        "profile": "owner-field-arm64-debug-only",
        "source_files": hash_paths(root, current),
    }
    return (json.dumps(value, ensure_ascii=True, sort_keys=True, separators=(",", ":")) + "\n").encode("ascii")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--checkout", type=Path, required=True)
    parser.add_argument("--expected-revision", required=True)
    parser.add_argument("--expected-feature")
    parser.add_argument("--manifest", type=Path, required=True, help="New file outside checkout")
    parser.add_argument("--github-output", type=Path)
    args = parser.parse_args()
    root = args.checkout.resolve(strict=True)
    target = args.manifest.resolve()
    if target.is_relative_to(root):
        parser.error("Write this manifest outside the pristine checkout")
    data = generate(root, args.expected_revision, args.expected_feature)
    with target.open("xb") as f:
        f.write(data)
    digest = hashlib.sha256(data).hexdigest()
    values = f"source_revision={args.expected_revision}\nroute_sha256={digest}\n"
    if args.github_output:
        with args.github_output.open("a", encoding="ascii") as f:
            f.write(values)
    print(values, end="")


if __name__ == "__main__":
    main()
