# SPDX-License-Identifier: Apache-2.0
"""Synthetic regression checks for the three independent bank visits."""
import unittest

import test_river_bankwatch
from river_evidence_review import review_supper


class Supper(unittest.TestCase):
    def setUp(self):
        post = test_river_bankwatch.BankWatch()
        post.setUp()
        self.cast = "files/journey/fish-55.tsv"
        self.back = "files/journey/fish-66.tsv"
        self.post = post.trace
        tag = "VPC1 and rendered seed=12 profile=0 terrain=4 reopened="
        def log(*events):
            return ("header\n" + "\n".join("0\t0\t0\t0\t0\t0\tboot\t" + e for e in events)).encode()
        self.data = {**post.data,
                     self.cast: log(tag+"false", "accepted Reel +1 Lumen", "accepted Cook +125C = 125",
                                    "manual save verified", "complete reopened=false"),
                     self.back: log(tag+"true", "complete reopened=true")}

    def test_each_trip_is_required_once(self):
        review_supper(self.data)
        for key in (self.cast, self.back, self.post):
            with self.subTest(missing=key), self.assertRaises(ValueError):
                review_supper({k: v for k, v in self.data.items() if k != key})
            with self.subTest(duplicate=key), self.assertRaises(ValueError):
                review_supper({**self.data, "files/journey/fish-88.tsv": self.data[key]})

    def test_a_catch_cannot_move_to_the_return_or_post(self):
        payment = b"accepted Cook +125C = 125"
        for key in (self.back, self.post):
            with self.subTest(destination=key), self.assertRaises(ValueError):
                review_supper({**self.data, self.cast: self.data[self.cast].replace(payment, b""),
                               key: self.data[key] + b"\n" + payment})

    def test_reject_replayed_or_mixed_world(self):
        for key, old, new in ((self.cast, b"12 ", b"54 "), (self.back, b"true", b"false"),
                              (self.cast, b"+1 Lumen", b"+2 Lumen")):
            with self.subTest(file=key, change=new), self.assertRaises(ValueError):
                review_supper({**self.data, key: self.data[key].replace(old, new)})
