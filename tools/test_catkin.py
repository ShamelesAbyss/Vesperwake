# SPDX-License-Identifier: Apache-2.0
"""Check the actual scene cuts sampled by Lanternfen, Water Road and Sporelight."""
from pathlib import Path
import gzip
import hashlib
import unittest


class BankPlants(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        path = Path(__file__).resolve().parents[1] / "app/src/main/assets/prisma/lanternfen.rgba.gz"
        with gzip.open(path, "rb") as stream:
            cls.page = stream.read(512*512*4+1)

    def cut(self, x, y, w, h):
        self.assertEqual(len(self.page), 512*512*4)
        return b"".join(self.page[(j*512+x)*4:(j*512+x+w)*4] for j in range(y, y+h))

    def test_shared_wood_and_underground_willow(self):
        # Buttonwood bark and the shared two-frame cut, including its gutter.
        for rect, expected in [
            ((283, 320, 16, 22), "07bb3adb5f9e6a517793330c641ae5800190bc2e579269b58de43b7e67383393"),
            ((290, 484, 64, 25), "cd4ed22de42d9dba5e7caf328577d0f544447b05e31e616390d250186c2c75d6"),
        ]:
            self.assertEqual(hashlib.sha256(self.cut(*rect)).hexdigest(), expected)

    def test_opaque_branches_and_blades_reach_the_bank(self):
        cuts = [(362, 170, 96, 126)] + [(2+28*i, 398, 24, 24) for i in range(6)]
        for x, y, w, h in cuts:
            with self.subTest(x=x, y=y):
                mask = self.cut(x, y, w, h)[3::4]
                ink = {(i % w, i // w) for i, a in enumerate(mask) if a >= 128}
                roots = {p for p in ink if p[1] == h-1}
                self.assertTrue(roots)
                ink -= roots
                while roots:
                    u, v = roots.pop()
                    for i in range(u-1, u+2):
                        for j in range(v-1, v+2):
                            if (i, j) in ink:
                                ink.remove((i, j))
                                roots.add((i, j))
                self.assertFalse(ink, f"detached pixels in {x},{y}")

    def test_wick_heads_sway_without_moving_the_roots(self):
        reeds = [self.cut(2+28*i, 398, 24, 24) for i in range(6)]
        self.assertEqual(len(set(reeds)), 6)
        self.assertEqual(len({r[-3*24*4:] for r in reeds[:3]}), 1)
        self.assertEqual(len({r[:8*24*4] for r in reeds[:3]}), 3)


if __name__ == "__main__":
    unittest.main()
