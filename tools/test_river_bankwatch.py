# SPDX-License-Identifier: Apache-2.0
"""Synthetic negative tests of the route reader, never device evidence."""
import json
import unittest

from river_captures import check_bankwatch


class BankWatch(unittest.TestCase):
    def setUp(self):
        stem = "files/journey/fish-77"
        self.trace = stem + ".tsv"
        self.data = {stem + "-post-" + phase + ".png": phase.encode() for phase in ("idle", "flag", "catch")}
        self.post = "files/journey/nightBankwatch.json"
        for i, label in enumerate(("nightFishing", "nightFishReopen", "nightBankwatch")):
            self.data[f"files/journey/{label}.json"] = json.dumps({
                "git_short_sha": "d3c62f0", "app_version": "test", "build_flavor": "guest",
                "renderer_backend": {"lumen": {
                    "actual_presents_accepted": 17 + i, "active_backend": "DIRECT_VULKAN",
                    "proven_direct_vulkan": True, "dropped_critical_quads": 0,
                }},
            }).encode()
        rows = ["header"]
        for i, (x, name) in enumerate((
                (42, "flag=false rect=idle"), (42, "image fish-77-post-idle.png"),
                (46, "tap Cast line"), (46, "cast at post"), (46, "tap Trail"),
                (42, "flag=true rect=flag"), (42, "tap Trail · Bite E 4"), (42, "full Trail Cut down"),
                (46, "tap Interact · Fish"), (46, "tap Reel +1 Lumen"), (46, "caught at post"),
                (46, "image fish-77-post-flag.png"), (46, "image fish-77-post-catch.png"))):
            if name.startswith(("tap ", "full Trail ")):
                name += " Rect(138, 236 - 271, 301)"
            rows.append(f"0\t{i}\t{x}.5\t5.28\t{int(i<10)}\t{int(i>=10)}\tpost\t{name}")
        rows.append("0\t13\t46.5\t5.28\t0\t1\tpost\tBANK_HUD_PASS flag=5 catch=10 pick=0 glyphs=16 popup=0 history=1")
        self.data[self.trace] = "\n".join(rows).encode()

    def test_requires_proven_same_build_post_render(self):
        for field, value in (("proven_direct_vulkan", 1), ("active_backend", "CANVAS"),
                             ("actual_presents_accepted", 0), ("actual_presents_accepted", True),
                             ("dropped_critical_quads", 1), ("dropped_critical_quads", False)):
            bad = json.loads(self.data[self.post])
            bad["renderer_backend"]["lumen"][field] = value
            with self.subTest(field=field, value=value), self.assertRaises(ValueError):
                check_bankwatch({**self.data, self.post: json.dumps(bad).encode()})
        for raw in (b"null", b"{}", b"invalid", self.data["files/journey/nightFishing.json"],
                    self.data[self.post].replace(b"d3c62f0", b"0000001")):
            with self.subTest(bad=raw), self.assertRaises(ValueError):
                check_bankwatch({**self.data, self.post: raw})

    def test_single_trip(self):
        check_bankwatch(self.data)
        for old, new in [(b"flag=true", b"flag=false"), (b"46.5", b"45.8"), (b"42.5", b"46.0"),
                         (b"5\t42", b"3\t42"), (b"0\t1\tpost", b"1\t0\tpost"), (b"77-post", b"78-post")]:
            with self.subTest(change=new), self.assertRaises(ValueError):
                check_bankwatch({**self.data, self.trace: self.data[self.trace].replace(old, new)})

    def test_artifacts_cannot_substitute(self):
        for key in self.data:
            with self.subTest(missing=key), self.assertRaises(ValueError):
                check_bankwatch({k:v for k,v in self.data.items() if k!=key})
        with self.assertRaises(ValueError):
            check_bankwatch({**self.data, "files/journey/fish-77-post-catch.png": b"idle"})

    def test_touch_the_bearing_at_home_then_return_to_fish(self):
        trace = self.data[self.trace].decode()
        for name in ("tap Trail Rect", "tap Trail · Bite", "full Trail", "tap Interact"):
            row, = (line for line in trace.splitlines() if name in line)
            for replacement in ("", row + "\n" + row):
                bad = trace.replace(row + "\n", replacement + "\n" if replacement else "")
                with self.subTest(action=name, duplicate=bool(replacement)), self.assertRaises(ValueError):
                    check_bankwatch({**self.data, self.trace: bad.encode()})
        for old, new in (("Bite E 4", "Bite W 4"), ("Bite E 4", "Sedge E 4"), ("Bite E 4", "Bite E 3"),
                         ("full Trail Cut down", "tap Cut down"), ("Interact · Fish", "Interact · Trade"),
                         ("6\t42.5", "6\t46.5"), ("7\t42.5", "6\t42.5"), ("8\t46.5", "8\t42.5"),
                         ("1\t0\tpost\tfull", "0\t1\tpost\tfull"), ("flag=5", "flag=7"),
                         ("E 4 Rect(138,", "E 4 Rect(271,"), ("full Trail Cut down Rect", "full Trail Cut down")):
            self.assertIn(old, trace)
            with self.subTest(change=(old, new)), self.assertRaises(ValueError):
                check_bankwatch({**self.data, self.trace: trace.replace(old, new).encode()})

    def test_hud_belongs_to_the_paid_visit(self):
        trace = self.data[self.trace]
        body, receipt = trace.rsplit(b"\n", 1)
        check_bankwatch({**self.data, self.trace: trace.replace(b"catch=10", b"catch=11")})
        for bad in (body, trace + b"\n" + receipt, receipt + b"\n" + body):
            with self.subTest(tail=bad[-40:]), self.assertRaises(ValueError):
                check_bankwatch({**self.data, self.trace: bad})
        with self.assertRaises(ValueError):
            check_bankwatch({**self.data, "files/journey/fish-78.tsv": b"header\n" + receipt})
        for old, new in ((b"flag=5", b"flag=1"), (b"flag=5", b"flag=10"),
                         (b"catch=10", b"catch=8"), (b"catch=10", b"catch=14"),
                         (b"pick=0", b"pick=1"), (b"glyphs=16", b"glyphs=0"),
                         (b"popup=0", b"popup=1"), (b"history=1", b"history=0"),
                         (b"\t13\t46.5", b"\t11\t46.5"), (b"\t13\t46.5", b"\t13\t42.5"),
                         (b"0\t1\tpost\tBANK", b"1\t0\tpost\tBANK"),
                         (b"post\tBANK", b"cast\tBANK"), (b"tap Reel", b"tap Cast"),
                         (b"tap Cast line", b"tap Other")):
            with self.subTest(change=(old, new)), self.assertRaises(ValueError):
                check_bankwatch({**self.data, self.trace: trace.replace(old, new)})
