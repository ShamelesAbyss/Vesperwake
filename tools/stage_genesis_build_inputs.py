#!/usr/bin/env python3
"""Copy exact tracked Android build inputs to a fresh offline verification path."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import stat

ROOT_FILES = {"settings.gradle.kts", "build.gradle.kts", "gradle.properties"}
MODULES = {"app", "core"}
AUXILIARY = {"tools/verify_apk.py", "tools/verify_exploration_apks.py"}
HEX = re.compile(r"[0-9a-f]{40}\Z")
PART = re.compile(r"[A-Za-z0-9_.-]+\Z")


def selected(name):
    if not isinstance(name, str):
        return False
    parts = name.split("/")
    return (name in ROOT_FILES or name in AUXILIARY
        or len(parts) > 1 and parts[0] in MODULES
        and parts[1] not in ("build", ".gradle", ".kotlin"))


def checked_inputs(document, expected_tree, source):
    if not HEX.fullmatch(expected_tree) or document.get("sha") != expected_tree:
        raise ValueError("Git tree identity does not match the pinned tree")
    if document.get("truncated") is not False or not isinstance(document.get("tree"), list):
        raise ValueError("Expected a complete recursive Git tree")
    found = {}
    total = 0
    for entry in document["tree"]:
        name = entry.get("path")
        if not selected(name) or entry.get("type") == "tree":
            continue
        parts = name.split("/")
        if name in found or any(p in (".", "..") or not PART.fullmatch(p) for p in parts):
            raise ValueError(f"Invalid or duplicate input path: {name!r}")
        mode = entry.get("mode")
        blob = entry.get("sha")
        if entry.get("type") != "blob" or mode not in ("100644", "100755") or not isinstance(blob,str) or not HEX.fullmatch(blob):
            raise ValueError(f"Expected a regular pinned Git blob: {name}")
        p = source
        for part in parts:
            p /= part
            if p.is_symlink():
                raise ValueError(f"Source is a symlink: {name}")
        status = p.stat()
        if not stat.S_ISREG(status.st_mode) or entry.get("size") != status.st_size:
            raise ValueError(f"Source is not a regular file with the expected size: {name}")
        if status.st_size > 64 * 1024 * 1024 or total + status.st_size > 128 * 1024 * 1024:
            raise ValueError("Build input snapshot exceeds the developer-copy bound")
        total += status.st_size
        data = p.read_bytes()
        observed = hashlib.sha1(b"blob " + str(len(data)).encode("ascii") + b"\0" + data).hexdigest()
        actual = stat.S_IMODE(status.st_mode)
        if actual != (int(mode, 8) & 0o777) or observed != blob or entry.get("size") != len(data):
            raise ValueError(f"Source bytes or mode do not match: {name}")
        found[name] = (data, actual)
    required = ROOT_FILES | AUXILIARY | {f"{m}/build.gradle.kts" for m in MODULES}
    if not required <= found.keys() or any(not any(x.startswith(f"{m}/src/main/") for x in found) for m in MODULES):
        raise ValueError("Git tree is missing required Android build inputs")
    return found


def stage(document, expected_tree, source, destination):
    if destination.exists() or destination.is_symlink():
        raise ValueError("Destination must be a new directory")
    if destination.resolve().is_relative_to(source.resolve()):
        raise ValueError("Destination must not be inside source")
    files = checked_inputs(document, expected_tree, source)
    destination.mkdir()
    for name, (data, mode) in sorted(files.items()):
        target = destination / name
        target.parent.mkdir(parents=True,exist_ok=True)
        with target.open("xb") as out:
            out.write(data)
        target.chmod(mode)
    return len(files)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest",type=Path,help="readback of the GitHub recursive Git tree as JSON")
    parser.add_argument("tree",help="expected tree SHA from the pinned commit")
    parser.add_argument("source",type=Path)
    parser.add_argument("destination",type=Path)
    args = parser.parse_args()
    try:
        rows = stage(json.loads(args.manifest.read_text()),args.tree,args.source,args.destination)
    except (ValueError,OSError,AttributeError,TypeError) as exc:
        parser.exit(1,f"Input staging refused: {exc}\n")
    print(f"{rows} tracked Android build and verifier inputs match Git tree {args.tree}; copied to a clean path")


if __name__ == "__main__":
    main()
