#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Bind an independently obtained emulator receipt; never authorizes release."""
import json
import re

from verify_eidolith_v003_candidate import CERT, PKG, PREVIOUS_SHA


def require(condition, message):
    if not condition:
        raise ValueError(message)


def read_signed_upgrade_receipt(raw):
    """Reject duplicate keys before interpreting a trusted harness artifact."""
    require(type(raw) is bytes and len(raw) < 1024 * 1024,
            "receipt must be under 1 MiB")
    def object_pairs(pairs):
        obj = {}
        for key, value in pairs:
            require(key not in obj, "duplicate receipt key")
            obj[key] = value
        return obj
    return json.loads(raw.decode("utf-8"), object_pairs_hook=object_pairs)


def bind_signed_upgrade_v2(report, apk_hash, expected_source, expected_run):
    """Inputs must come from verified APK bytes and independently pinned CI metadata."""
    require(type(apk_hash) is str and re.fullmatch(r"[0-9a-f]{64}", apk_hash)
            and apk_hash != PREVIOUS_SHA, "invalid fresh candidate digest")
    require(type(expected_source) is str and re.fullmatch(r"[0-9a-f]{40}", expected_source),
            "invalid pinned source")
    require(type(expected_run) is str and re.fullmatch(r"[1-9][0-9]{0,19}", expected_run),
            "invalid pinned run")
    expected = {
        "schema": "vesperwake-eidolith-upgrade-v2",
        "qualification_run_id": expected_run,
        "source_commit": expected_source,
        "apk_sha256": apk_hash,
        "previous_sha256": PREVIOUS_SHA,
        "package": PKG,
        "candidate_version_code": 3,
        "previous_version_code": 2,
        "candidate_signer_sha256": CERT,
        "previous_signer_sha256": CERT,
        "execution_environment": "android_emulator",
        "normal_launch": True,
        "in_place_upgrade": True,
        "original_save_reopened": True,
        "inventory_preserved": True,
        "world_edits_preserved": True,
        "native_terrain_observed": True,
        "canvas_recovery_observed": False,
    }
    require(type(report) is dict and set(report) == set(expected), "receipt fields differ")
    for key, value in expected.items():
        require(type(report[key]) is type(value) and report[key] == value,
                "receipt mismatch: " + key)
