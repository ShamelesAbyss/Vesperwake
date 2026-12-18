# SPDX-License-Identifier: Apache-2.0
"""Validate the fresh oracle bundle and its exact packet rebinding before Vulkan consumes it."""
import hashlib
import pathlib
import re
import sys

DIGESTS = {
    "compact": "de4dc4567203bbb38e82e78baa933b205fb90400d620da5ba5ee1f02198c7736",
    "fold-size": "3f816f8af29f09242adf7210e79218e4cfb4bdaf5a9c15458fd95625288b8162",
}
ASSET = "38d4c4a7b30cdcfa10b338a70564f36a6d6afe8e83eb7ce2e926d9eee86804f3"

def require(result, msg):
    if not result:
        raise ValueError(msg)

def sha(data):
    return hashlib.sha256(data).hexdigest()

def fetch(path, size):
    require(path.stat().st_size == size, str(path) + " size")
    return path.read_bytes()

def verify(folder, templates):
    receipt_path = folder / "complete.txt"
    require(0 < receipt_path.stat().st_size < 1024, "receipt size")
    lines = receipt_path.read_text(encoding="ascii").splitlines()
    require(len(lines) == 5 and lines[:2] == ["canonical-edtp-canvas-v1", ASSET], "receipt/source")
    bank = fetch(folder / "canonical-finished-srgb-bank.rgba", 552960)
    digest = sha(bank)
    require(lines[2] == digest and digest != "d975e3aaed111ec81ab6fe7bccfdb94d3bce61f4593fee413ab6f2c69fd84309", "finished bank digest")
    component = r"([0-9a-f]{64})"
    for i, (name, w, h, count) in enumerate((("compact", 960, 636, 6), ("fold-size", 2076, 2152, 36)), start=3):
        entry = re.fullmatch(rf"{name} {w}x{h} draw=(?:[1-9]|1[0-6]) cached=(?:[1-9]|1[0-9]|2[0-4]) direct=0 packet={component} canvas={component}", lines[i])
        require(entry is not None, name + " lacked complete warmed/default cache evidence")
        original = fetch(templates / (name + ".edtp"), 144 + 152 * count)
        require(sha(original) == DIGESTS[name], name + " unrecognized template")
        rebound = fetch(folder / (name + ".edtp"), len(original))
        require(rebound == original[:112] + bytes.fromhex(digest) + original[144:], name + " illegal packet mutation")
        rgba = fetch(folder / (name + ".expected.rgba"), w * h * 4)
        require((sha(rebound), sha(rgba)) == entry.groups(), name + " receipt mismatch")
    print("EIDOLITH_CANONICAL_BUNDLE_VALIDATED: approved input; cache-complete Android capture only; no Vulkan comparison yet")

if __name__ == "__main__":
    try:
        verify(pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2]))
    except (IndexError, OSError, ValueError) as exc:
        sys.exit(f"canonical capture rejected: {exc}")
