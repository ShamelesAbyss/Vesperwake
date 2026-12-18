# SPDX-License-Identifier: Apache-2.0
import hashlib
import io
from pathlib import Path
import sys
import unittest
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
from qualify_eidolith_owner_field_apk import FILM, validate_cinematic, validate_signer


class AssetAndSignerTest(unittest.TestCase):
    def test_single_pinned_debug_signer_only(self):
        expected = "b" * 64
        result = (
            "Verified using v2 scheme (APK Signature Scheme v2): true\n"
            "Signer #1 certificate DN: C=US, O=Android, CN=Android Debug\n"
            f"Signer #1 certificate SHA-256 digest: {expected}\n"
        )
        self.assertEqual(validate_signer(result, expected), expected)
        production = "4a7206a2417cbe0369b512351d5523f12bd4766003e2646587770a4438b3b47f"
        for output, pin in (
            (result, "c" * 64),
            (result.replace(expected, production), production),
            (result.replace("true", "false"), expected),
            (result.replace("CN=Android Debug", "CN=Resigned"), expected),
            (result + f"Signer #2 certificate SHA-256 digest: {expected}\n", expected),
        ):
            with self.subTest(output=output, pin=pin), self.assertRaises(ValueError):
                validate_signer(output, pin)

    def test_exact_unique_stored_cinematic_only(self):
        film = "assets/" + FILM
        first = b"EXACT_MP4_BYTES"
        sha = hashlib.sha256(first).hexdigest()
        cases = (
            ([(film, first)], zipfile.ZIP_STORED, True),
            ([(film, first + b"x")], zipfile.ZIP_STORED, False),
            ([(film, first)], zipfile.ZIP_DEFLATED, False),
            ([(film, first), ("assets/extra.mp4", first)], zipfile.ZIP_STORED, False),
            ([(film.replace("assets", "data"), first)], zipfile.ZIP_STORED, False),
        )
        for blobs, compression, valid in cases:
            with self.subTest(blobs=blobs, compression=compression):
                buf = io.BytesIO()
                with zipfile.ZipFile(buf, "w", compression=compression) as wrote:
                    for path, data in blobs:
                        wrote.writestr(path, data)
                with zipfile.ZipFile(buf) as apk:
                    if valid:
                        self.assertEqual(validate_cinematic(apk, apk.namelist(), sha), sha)
                    else:
                        with self.assertRaises(ValueError):
                            validate_cinematic(apk, apk.namelist(), sha)
