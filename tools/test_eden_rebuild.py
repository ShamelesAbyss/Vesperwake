# SPDX-License-Identifier: Apache-2.0
"""Exercise package failures with tiny synthetic APKs. No signing material is used."""
from pathlib import Path
import gzip
import tempfile
import unittest
import warnings
import zipfile

import eden_rebuild as eden


class ColdBake(unittest.TestCase):
    def test_android_decompressed_or_still_compressed(self):
        name = "lanternfen.rgba.gz"
        pixels = bytes(512 * 512 * 4)
        blank = (512, 512), pixels
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "fixture.apk"
            for entry, content in ((name, gzip.compress(pixels)), (name[:-3], pixels)):
                with zipfile.ZipFile(path, "w") as z:
                    z.writestr("assets/prisma/" + entry, content)
                self.assertEqual(eden.from_apk(path, name), blank)
            with zipfile.ZipFile(path, "a") as z:
                z.writestr("assets/prisma/" + name, gzip.compress(pixels))
            with self.assertRaises(ValueError):
                eden.from_apk(path, name)

    def test_duplicate_truncated_missing_and_oversize_pages(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "broken.apk"
            with zipfile.ZipFile(path, "w") as z:
                z.writestr("assets/prisma/lanternfen.rgba", b"short")
                with warnings.catch_warnings():
                    warnings.simplefilter("ignore", UserWarning)
                    for _ in range(2):
                        z.writestr("assets/prisma/surveyor_atlas.png", b"duplicate")
            for name in eden.PAGES:
                with self.assertRaises(ValueError):
                    eden.from_apk(path, name)
            with self.assertRaises(ValueError):
                eden.pixels("lanternfen.rgba.gz", gzip.compress(bytes(512*512*4+1)))

    def test_damage_reports_first_coordinate_and_channel(self):
        a = bytes(24)
        b = a[:21] + b"!" + a[22:]
        with self.assertRaisesRegex(ValueError, r"\(2, 1\) channel G"):
            eden.compare("test page", ((3, 2), a), ((3, 2), b), "APK")


if __name__ == "__main__":
    unittest.main()
