"""Capture transport identity for two roles; not a visual oracle or attestation."""
import hashlib

from verify_android_capture_png import verify_bytes

GAME = "signed-gameplay.png"
SAVE = "signed-restored-slot.png"
CAPTURE_ROLES = {"gameplay": GAME, "restored_slot": SAVE}


def describe_capture(data):
    width, height = verify_bytes(data)
    return {"sha256": hashlib.sha256(data).hexdigest(), "width": width, "height": height}


def matches_capture(expected, measured):
    return (isinstance(expected, dict) and expected.keys() == measured.keys()
            and type(expected["width"]) is int and type(expected["height"]) is int
            and expected == measured)
