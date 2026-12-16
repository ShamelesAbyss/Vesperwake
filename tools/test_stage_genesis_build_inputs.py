import hashlib
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from stage_genesis_build_inputs import AUXILIARY, ROOT_FILES, stage

TREE = "01" * 20
REQUIRED = sorted(ROOT_FILES | AUXILIARY |
    {"app/build.gradle.kts","core/build.gradle.kts","app/src/main/a.kt","core/src/main/c.kt"})


class Snapshot(unittest.TestCase):
    def setUp(self):
        self.tmp = TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        p = Path(self.tmp.name)
        self.source, self.dest = p/"source", p/"copy"
        self.source.mkdir()
        self.entries = []
        for name in REQUIRED:
            f = self.source/name
            f.parent.mkdir(parents=True,exist_ok=True)
            data = (name+"\n").encode()
            f.write_bytes(data)
            f.chmod(0o644)
            sha = hashlib.sha1(b"blob "+str(len(data)).encode()+b"\0"+data).hexdigest()
            self.entries.append({"path":name,"sha":sha,"type":"blob","size":len(data),"mode":"100644"})
        self.doc = {"sha":TREE,"truncated":False,"tree":self.entries}

    def copy(self):
        return stage(self.doc,TREE,self.source,self.dest)

    def refusal(self):
        with self.assertRaises((ValueError,OSError)):
            self.copy()
        self.assertFalse(self.dest.exists())

    def test_exact(self):
        (self.source/"untested.txt").touch()
        self.assertEqual(self.copy(),len(REQUIRED))
        self.assertFalse((self.dest/"untested.txt").exists())
        self.assertEqual((self.dest/REQUIRED[-1]).read_bytes(),(self.source/REQUIRED[-1]).read_bytes())
        with self.assertRaises(ValueError):
            self.copy()

    def test_blob_changed(self):
        p=self.source/REQUIRED[0]
        p.write_bytes(b"x"*p.stat().st_size)
        self.refusal()

    def test_mode_changed(self):
        (self.source/REQUIRED[0]).chmod(0o755)
        self.refusal()

    def test_symlink(self):
        p=self.source/REQUIRED[0]
        p.unlink()
        p.symlink_to(self.source/REQUIRED[1])
        self.refusal()

    def test_missing(self):
        self.entries.pop()
        self.refusal()

    def test_duplicate(self):
        self.entries.append(self.entries[0])
        self.refusal()

    def test_unexpected_tree(self):
        self.doc["sha"]="02"*20
        self.refusal()

    def test_truncated_tree(self):
        self.doc["truncated"]=True
        self.refusal()

    def test_parent_traversal(self):
        self.entries.append(dict(self.entries[0],path="app/src/../../README.md"))
        self.refusal()


if __name__ == "__main__":
    unittest.main()
