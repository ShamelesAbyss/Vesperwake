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
            rows.append(f"0\t{i}\t{x}.5\t5.28\t{int(i<4)}\t{int(i>=4)}\tpost\t{name}")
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
