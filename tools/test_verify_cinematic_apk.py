import hashlib
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import warnings
import zipfile

import verify_cinematic_apk as gate


class OpeningGate(unittest.TestCase):
    def fixture(self, specs):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        apk = Path(folder.name) / "fixture.apk"
        with zipfile.ZipFile(apk, "w") as archive, warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            for name, data, mode in specs:
                archive.writestr(name, data, compress_type=mode)
        return apk

    def test_exact_stored_asset_only(self):
        data = b"small canonical fixture"
        entry = gate.MASTER_PATH
        stored = zipfile.ZIP_STORED
        digest = hashlib.sha256(data).hexdigest()
        cases = [
            ("exact", [(entry, data, stored)], None),
            ("wrong path", [("lookalike.mp4", data, stored)], "exactly one"),
            ("duplicates", [(entry, data, stored), (entry, data, stored)], "exactly one"),
            ("size", [(entry, data+b"!", stored)], "recompression"),
            ("compression", [(entry, data, zipfile.ZIP_DEFLATED)], "recompression"),
            ("same length altered", [(entry, b"!" + data[1:], stored)], "original master"),
        ]
        with patch.multiple(gate, MASTER_BYTES=len(data), MASTER_SHA256=digest):
            for label, members, error in cases:
                with self.subTest(label=label):
                    apk = self.fixture(members)
                    if error:
                        with self.assertRaisesRegex(ValueError,error):
                            gate.verify(apk)
                    else:
                        self.assertEqual(gate.verify(apk),digest)
