# SPDX-License-Identifier: Apache-2.0
"""Association tests only. The guest supplies real pixels and measurements."""
import unittest

from river_captures import check_mycelith


class KeeperVisit(unittest.TestCase):
    def setUp(self):
        self.events = [
            "VELVETDEEP_DRAW_PASS seed=142 host=-19,44 lamp=-18,43",
            "MYCELITH_DRAW_PASS seed=142 host=-19,44 lamp=-18,43",
            "image 123-nightfall-mycelith.png",
            "MYCELITH_VISIBLE seed=142 cap=9 shade=5 coat=4 area=Rect(338, 490 - 435, 551)",
            "image 123-nightfall-lacewing.png",
            "image 123-nightfall-lacewing-next.png",
            "LACEWING_VISIBLE rect=Rect(401, 485 - 470, 508)",
            "SHEARLIGHT_HARVEST_PASS seed=142 receiver=-22,44 moss=1,3 saved=1",
        ]

    def visit(self, events):
        files = {"files/journey/" + e[6:]: b"frame" for e in self.events if e.startswith("image ")}
        files["files/journey/123.tsv"] = "".join(
            f"{i}\t{i}\t-18.4\t43.276\tnightfall\t{e}\n" for i, e in enumerate(events)
        ).encode()
        return files

    def test_visit(self):
        check_mycelith(self.visit(self.events))

    def test_missing_swapped_and_repeated(self):
        for i in range(len(self.events)):
            for count in (0, 2):
                with self.assertRaises(ValueError):
                    check_mycelith(self.visit(self.events[:i] + [self.events[i]] * count + self.events[i+1:]))
        with self.assertRaises(ValueError):
            check_mycelith(self.visit(self.events[::-1]))

    def test_previous_visit(self):
        for stage in ("mycelith", "lacewing", "lacewing-next"):
            files = self.visit(self.events)
            key = f"files/journey/123-nightfall-{stage}.png"
            files[key.replace("123", "124")] = files.pop(key)
            with self.assertRaises(ValueError):
                check_mycelith(files)

    def test_crop(self):
        for loss in ("cap=9", "shade=5", "coat=4", "seed=142"):
            events = self.events.copy()
            events[3] = events[3].replace(loss, loss[:-1] + "0")
            with self.assertRaises(ValueError):
                check_mycelith(self.visit(events))
