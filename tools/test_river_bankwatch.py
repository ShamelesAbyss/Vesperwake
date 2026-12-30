# SPDX-License-Identifier: Apache-2.0
"""Synthetic negative tests of the route reader, never device evidence."""
import unittest

from river_captures import check_bankwatch


class BankWatch(unittest.TestCase):
    def setUp(self):
        stem = "files/journey/fish-77"
        self.trace = stem + ".tsv"
        self.data = {stem + "-post-" + phase + ".png": phase.encode() for phase in ("idle", "flag", "catch")}
        rows = ["header"]
        for i, (x, name) in enumerate(((42, "flag=false rect=idle"), (42, "image fish-77-post-idle.png"),
                                      (46, "cast at post"), (42, "flag=true rect=flag"), (46, "caught at post"),
                                      (46, "image fish-77-post-flag.png"), (46, "image fish-77-post-catch.png"))):
            if i in (2, 4):
                action = "Cast line" if i == 2 else "Reel +1 Lumen"
                rows.append(f"0\t{i}\t46.5\t5.28\t1\t0\tpost\ttap {action} Rect(138, 236 - 271, 301)")
            rows.append(f"0\t{i}\t{x}.5\t5.28\t{int(i<4)}\t{int(i>=4)}\tpost\t{name}")
        rows.append("0\t7\t46.5\t5.28\t0\t1\tpost\tBANK_HUD_PASS flag=3 catch=4 pick=0 glyphs=16 popup=0 history=1")
        self.data[self.trace] = "\n".join(rows).encode()

    def test_single_trip(self):
        check_bankwatch(self.data)
        for old, new in [(b"flag=true", b"flag=false"), (b"46.5", b"45.8"), (b"42.5", b"46.0"),
                         (b"3\t42", b"2\t42"), (b"0\t1\tpost", b"1\t0\tpost"), (b"77-post", b"78-post")]:
            with self.subTest(change=new), self.assertRaises(ValueError):
                check_bankwatch({**self.data, self.trace: self.data[self.trace].replace(old, new)})

    def test_artifacts_cannot_substitute(self):
        for key in self.data:
            with self.subTest(missing=key), self.assertRaises(ValueError):
                check_bankwatch({k:v for k,v in self.data.items() if k!=key})
        with self.assertRaises(ValueError):
            check_bankwatch({**self.data, "files/journey/fish-77-post-catch.png": b"idle"})

    def test_hud_belongs_to_the_paid_visit(self):
        trace = self.data[self.trace]
        body, receipt = trace.rsplit(b"\n", 1)
        check_bankwatch({**self.data, self.trace: trace.replace(b"catch=4", b"catch=5")})
        for bad in (body, trace + b"\n" + receipt, receipt + b"\n" + body):
            with self.subTest(tail=bad[-40:]), self.assertRaises(ValueError):
                check_bankwatch({**self.data, self.trace: bad})
        with self.assertRaises(ValueError):
            check_bankwatch({**self.data, "files/journey/fish-78.tsv": b"header\n" + receipt})
        for old, new in ((b"flag=3", b"flag=1"), (b"flag=3", b"flag=4"),
                         (b"catch=4", b"catch=3"), (b"catch=4", b"catch=8"),
                         (b"pick=0", b"pick=1"), (b"glyphs=16", b"glyphs=0"),
                         (b"popup=0", b"popup=1"), (b"history=1", b"history=0"),
                         (b"\t7\t46.5", b"\t5\t46.5"), (b"\t7\t46.5", b"\t7\t42.5"),
                         (b"0\t1\tpost\tBANK", b"1\t0\tpost\tBANK"),
                         (b"post\tBANK", b"cast\tBANK"), (b"tap Reel", b"tap Cast"),
                         (b"tap Cast line", b"tap Other")):
            with self.subTest(change=(old, new)), self.assertRaises(ValueError):
                check_bankwatch({**self.data, self.trace: trace.replace(old, new)})
