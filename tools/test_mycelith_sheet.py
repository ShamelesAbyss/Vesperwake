# SPDX-License-Identifier: Apache-2.0
"""Fast checks using just the game files. The host exporter is tested separately."""
import gzip
import importlib.util
import re
from pathlib import Path
import tempfile
import unittest
import zipfile

spec = importlib.util.spec_from_file_location("mycelith_sheet", Path(__file__).with_name("mycelith_sheet.py"))
sheet = importlib.util.module_from_spec(spec)
spec.loader.exec_module(sheet)


class MycelithTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.strip = gzip.decompress((sheet.ROOT/sheet.ASSET).read_bytes())
        cls.index = (sheet.ROOT/sheet.INDEX).read_text(encoding="utf8")

    def numbers(self, name, kind=int):
        match = re.search("private val "+name+r" = \w+ArrayOf\(([^()]+)\)", self.index)
        self.assertIsNotNone(match)
        return [kind(v.strip().removesuffix("f")) for v in match[1].split(",")]

    def rectangles(self):
        coords = self.numbers("rect")
        self.assertEqual(len(coords), 37*6)
        return [coords[i:i+6] for i in range(0, len(coords), 6)]

    def test_each_pixel_returns_to_its_original_frame(self):
        # Reverse the crop using only the shipped pivots. The original clear
        # borders and 2 px gutters contain transparent black.
        original = bytearray(480*300*4)
        for i, (x, y, w, h, px, py) in enumerate(self.rectangles()[:34]):
            left = (i % 8)*60 + 2 + 28-px
            top = (i//8)*60 + 2 + 49-py
            for j in range(h):
                start = ((top+j)*480+left)*4
                original[start:start+w*4] = sheet.rectangle(self.strip, sheet.W, x, y+j, w, 1)
        self.assertEqual(sheet.sha(original), sheet.REFERENCES["mycelith.rgba"])

    def test_straight_alpha_extrusion_and_rooting(self):
        self.assertEqual(len(self.strip), 1956*52*4)
        self.assertEqual(set(self.strip[3::4]), {0, 255})
        expected = bytes(v % 256 for v in self.numbers("expected"))
        self.assertEqual(expected.hex(), sheet.sha(self.strip))
        edge = 0
        fungi = []
        for i, (x, y, w, h, px, py) in enumerate(self.rectangles()):
            self.assertGreaterEqual(x-2, edge)
            edge = x+w+2
            self.assertLessEqual(edge, sheet.W)
            self.assertEqual(y, 2)
            self.assertLessEqual(y+h+2, sheet.H)
            def pixel(u, v):
                k = ((v+y)*sheet.W+x+u)*4
                return self.strip[k:k+4]
            for v in range(-2, h+2):
                for u in range(-2, w+2):
                    if u < 0 or u >= w or v < 0 or v >= h:
                        self.assertEqual(pixel(u, v), pixel(max(0, min(w-1, u)), max(0, min(h-1, v))))
            if i >= 34:
                self.assertEqual(py, h)
                self.assertEqual(pixel(px, py-1)[3], 255)
                fungi.append(sheet.rectangle(self.strip, sheet.W, x, y, w, h))
        self.assertEqual(len(set(fungi)), 3)
        self.assertFalse(any(sheet.rectangle(self.strip, sheet.W, edge, 0, sheet.W-edge, sheet.H)))

    def test_animation_gaze_and_support(self):
        self.assertEqual(self.numbers("period"), [140, 100, 150, 140, 110])
        self.assertEqual(self.numbers("start"), [0, 8, 16, 22, 28, 34])
        anchors, eyes = self.numbers("sockets", float), self.numbers("aperture", float)
        self.assertEqual(len(anchors), 34*16)
        self.assertEqual(len(eyes), 34)
        self.assertGreater(max(eyes[16:22]), 1)
        self.assertLess(min(eyes[28:34]), 0.5)
        for i, (_, _, w, h, _, _) in enumerate(self.rectangles()[:34]):
            for s in range(8):
                x, y = anchors[i*16+2*s:i*16+2*s+2]
                self.assertTrue(0 <= x <= w and 0 <= y <= h)
        # Screen-space drift after projecting the recentered walk's root travel.
        roots = self.numbers("root", float)
        self.assertEqual(len(roots), 8)
        for foot, frames in [(4, range(4)), (5, range(4, 8))]:
            planted = [anchors[(8+i)*16+2*foot] - self.rectangles()[8+i][4] +
                       roots[i]*sheet.math.cos(0.25) for i in frames]
            self.assertLess(max(planted)-min(planted), 0.02)

    def test_archive_roundtrip_and_corruption(self):
        with tempfile.TemporaryDirectory() as d:
            apk = Path(d)/"assets.zip"
            for suffix in ("", ".gz"):
                for good in (True, False):
                    raw = self.strip if good else self.strip[:-4]
                    with zipfile.ZipFile(apk, "w") as pack:
                        pack.writestr("assets/prisma/mycelith.rgba"+suffix, gzip.compress(raw) if suffix else raw)
                    if good:
                        sheet.verify_apk(apk, self.strip)
                    else:
                        with self.assertRaises(ValueError):
                            sheet.verify_apk(apk, self.strip)
            with zipfile.ZipFile(apk, "a") as pack:
                pack.writestr("assets/prisma/mycelith.rgba", self.strip)
            with self.assertRaisesRegex(ValueError, "ambiguous"):
                sheet.verify_apk(apk, self.strip)


if __name__ == "__main__":
    unittest.main()
