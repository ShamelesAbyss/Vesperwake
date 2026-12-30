# SPDX-License-Identifier: Apache-2.0
"""Synthetic failures for the Moonfir roof reader. No gameplay evidence."""
import unittest

from river_captures import check_roost


class MoonfirRoof(unittest.TestCase):
    def setUp(self):
        self.data = {}
        for n, leg, changes in (
            (77, "camp", (("empty", 0), ("one", 1), ("full", 4))),
            (82, "homecheck", (("restored", 4), ("three", 3), ("returned", 0))),
        ):
            rows = []
            for i, (stage, boards) in enumerate(changes):
                name = f"{n}-{leg}-loft-{stage}.png"
                self.data["files/journey/" + name] = name.encode()
                tick = i * 4 + 1
                for message in (
                    f"state loft-{stage} Timber loft {boards} of 6 Carrying {4-boards} wood Stored {boards}",
                    "image " + name,
                    f"GABLE_TOUCH_PASS loft-{stage} boards={boards} quads={71 if boards >= 3 else 0}",
                ):
                    rows.append(f"0\t{tick}\t294.38\t6.279\t{leg}\t{message}")
                    tick += 1
            rows.append(f"0\t41\t294.38\t6.279\t{leg}\tmanual save verified")
            self.data[f"files/journey/{n}.tsv"] = "\n".join(rows).encode()
            self.data[f"files/journey/{n}-{leg}-homeward.png"] = b"journal"

    def test_both_visits(self):
        self.assertEqual([p[0] for p in check_roost(self.data).values()], [0, 1, 4, 4, 3, 0])

    def test_missing_or_replayed(self):
        for key in self.data:
            with self.subTest(missing=key), self.assertRaises(ValueError):
                check_roost({k: v for k, v in self.data.items() if k != key})
        with self.assertRaises(ValueError):
            check_roost({**self.data, "files/journey/98-camp-loft-three.png": b"extra"})
        again = self.data["files/journey/77-camp-loft-full.png"]
        with self.assertRaises(ValueError):
            check_roost({**self.data, "files/journey/82-homecheck-loft-restored.png": again})

    def test_stale_or_mislabelled(self):
        key = "files/journey/82.tsv"
        for old, new in (
            (b"Carrying 1 wood", b"Carrying 2 wood"), (b"boards=3", b"boards=1"),
            (b"quads=71", b"quads=0"), (b"quads=0", b"quads=71"), (b"quads=71", b"quads=97"),
            (b"294.38", b"295.38"), (b"0\t5\t", b"0\t2\t"), (b"image 82", b"image 77"),
            (b"manual save verified", b"pending"),
        ):
            with self.subTest(old=old, new=new), self.assertRaises(ValueError):
                check_roost({**self.data, key: self.data[key].replace(old, new)})
