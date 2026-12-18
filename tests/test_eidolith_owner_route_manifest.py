# SPDX-License-Identifier: Apache-2.0
from pathlib import Path
import hashlib
import json
import subprocess
import tempfile
import unittest
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
from eidolith_owner_route_manifest import REQUIRED, generate  # noqa: E402


class ExactRouteTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.repo = Path(self.tmp.name).resolve()
        self.git("init", "-q")
        for name in REQUIRED:
            p = self.repo / name
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_bytes(("body of " + name).encode())
        self.git("add", "--all")
        self.git("commit", "-qm", "fixture")
        self.head = self.git("rev-parse", "HEAD")

    def git(self, *args):
        return subprocess.check_output(["git", "-C", str(self.repo), "-c",
            "user.name=fixture", "-c", "user.email=fixture@example.com", *args],
            stderr=subprocess.DEVNULL).decode().strip()

    def test_reproducible_and_archived_paths(self):
        first = generate(self.repo, self.head, self.head)
        second = generate(self.repo, self.head, self.head)
        self.assertEqual(first, second)
        m = json.loads(first)
        self.assertEqual(m["source_revision"], self.head)
        self.assertEqual(m["source_files"]["app/build.gradle.kts"]["sha256"],
                         hashlib.sha256(b"body of app/build.gradle.kts").hexdigest())

    def test_untracked_dirty_and_wrong_head_rejected(self):
        with self.assertRaises(ValueError):
            generate(self.repo, "a" * 40)
        (self.repo / "untracked").write_text("unexpected")
        with self.assertRaises(ValueError):
            generate(self.repo, self.head)
        (self.repo / "untracked").unlink()
        (self.repo / "app/build.gradle.kts").write_text("modification")
        with self.assertRaises(ValueError):
            generate(self.repo, self.head)

    def test_missing_runtime_route_rejected(self):
        self.git("rm", "app/build.gradle.kts")
        self.git("commit", "-qm", "broken")
        with self.assertRaisesRegex(ValueError, "Missing owner lane routes"):
            generate(self.repo, self.git("rev-parse", "HEAD"))
