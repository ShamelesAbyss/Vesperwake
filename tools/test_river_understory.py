# SPDX-License-Identifier: Apache-2.0
"""Check the capture association in isolation. No emulator evidence is created."""
import unittest

from river_captures import check_understory


class GardenEvidence(unittest.TestCase):
    def setUp(self):
        self.key = "files/journey/123.tsv"
        self.files = {}
        self.lines = ["uptime_ms\ttick\tx\ty\tleg\tevent"]
        for index, (state, side) in enumerate((("dim", 1), ("lit", 1), ("cut", -1))):
            key = "123-nightfall-understory-" + state + ".png"
            self.files["files/journey/" + key] = state.encode()
            for event in ("image " + key, f"UND1_VISIBLE state={state} dir={side} cool=8 warm=16",
                          f"DIP1_WEST state={state} ribs=31",
                          f"THIMBLEWICK_VISIBLE state={state} west=27 east={0 if state == 'cut' else 21}"):
                self.lines.append(f"{index}\t{index+10}\t42.5\t16.25\tnightfall\t{event}")
        self.files["files/journey/123-nightfall-thimblewick.png"] = b"saved west workshop"
        self.lines.extend(["3\t14\t42.5\t16.25\tnightfall\timage 123-nightfall-thimblewick.png",
                           "3\t14\t42.5\t16.25\tnightfall\tTHIMBLEWICK_JOURNAL west=Mallow east=absent mint=67 brick=81 eastBrick=0 rubble=45"])
        self.lines.append("4\t15\t42.5\t16.25\tnightfall\tTHIMBLEWICK_PAUSE west=Mallow plate=Rect(11, 17 - 227, 81)")
        self.lines.append("5\t16\t42.5\t16.25\tnightfall\tUND1_DRAW_PASS seed=142 floor=42,17 "
                          "lamp=44,16 cut=43,17 stone=12,13 lumen=1,0")
        self.files[self.key] = "\n".join(self.lines).encode()

    def test_complete_visit(self):
        check_understory(self.files)

    def test_both_faces_must_be_live_before_mining(self):
        for state in ("dim", "lit", "cut"):
            old = f"DIP1_WEST state={state} ribs=31".encode()
            for new in (b"", old[:-2] + b"7", old + b" replay", old.replace(b"WEST", b"EAST")):
                with self.subTest(state=state, new=new), self.assertRaises(ValueError):
                    check_understory({**self.files, self.key: self.files[self.key].replace(old, new)})

    def test_residents_follow_the_two_real_walls(self):
        for old, new in [(b"west=27", b"west=5"), (b"east=21", b"east=0"),
                         (b"east=0", b"east=21"), (b"THIMBLEWICK_VISIBLE", b"")]:
            with self.subTest(old=old), self.assertRaises(ValueError):
                check_understory({**self.files, self.key: self.files[self.key].replace(old, new)})

    def test_journal_is_bound_to_the_remaining_room_and_return(self):
        for a, b in [(b"west=Mallow", b"west=Purl"), (b"mint=67", b"mint=5"),
                     (b"eastBrick=0", b"eastBrick=18"), (b"rubble=45", b"rubble=5"),
                     (b"brick=81", b"brick=0"), (b"123-nightfall-thimblewick", b"125-nightfall-thimblewick"),
                     (b"4\t15", b"4\t14")]:
            with self.subTest(mutation=a), self.assertRaises(ValueError):
                check_understory({**self.files, self.key: self.files[self.key].replace(a, b)})
        with self.assertRaises(ValueError):
            check_understory({k: v for k, v in self.files.items() if "thimblewick" not in k})

    def test_pause_requires_a_readable_same_room_visit_before_return(self):
        for a, b in [(b"THIMBLEWICK_PAUSE", b"THIMBLEWICK_OTHER"),
                     (b"west=Mallow plate", b"west=Purl plate"),
                     (b"227, 81", b"118, 81"), (b"227, 81", b"227, 48"),
                     (b"5\t16", b"5\t14")]:
            with self.subTest(mutation=b), self.assertRaises(ValueError):
                check_understory({**self.files, self.key: self.files[self.key].replace(a, b)})

    def test_missing_or_foreign_receipt(self):
        for old, new in [(b"stone=12,13", b"stone=12,12"), (b"cut dir=-1", b"cut dir=1"),
                         (b"image 123-", b"image 124-"), (b"\t11\t", b"\t10\t")]:
            with self.subTest(old=old), self.assertRaises(ValueError):
                check_understory({**self.files, self.key: self.files[self.key].replace(old, new)})

    def test_mixed_expeditions_and_replayed_pixels(self):
        with self.assertRaises(ValueError):
            check_understory({**self.files, "files/journey/999.tsv": self.files[self.key]})
        for index in range(3):
            remaining = self.files.copy()
            key = list(remaining)[index]
            del remaining[key]
            with self.assertRaises(ValueError):
                check_understory(remaining)
            remaining[key] = self.files[list(self.files)[(index + 1) % 3]]
            with self.assertRaises(ValueError):
                check_understory(remaining)
