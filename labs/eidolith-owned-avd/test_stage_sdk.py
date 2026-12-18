# SPDX-License-Identifier: Apache-2.0
from io import BytesIO
from pathlib import Path
import stat
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile, ZipInfo
import warnings

from stage_sdk import Envelope, stage_archive, validate_members


def scan(rows, envelope=None):
    buffer=BytesIO()
    with warnings.catch_warnings(), ZipFile(buffer,'w') as z:
        warnings.simplefilter('ignore',UserWarning)
        for name, mode, data in rows:
            e=ZipInfo(name); e.create_system=3; e.external_attr=mode << 16
            z.writestr(e,data)
    with ZipFile(buffer) as z:
        return validate_members(z,envelope or Envelope('root',len(rows),sum(len(r[2]) for r in rows)))


REG=stat.S_IFREG|0o644
DIR=stat.S_IFDIR|0o755


class Scope(unittest.TestCase):
    def test_expected_regular_tree(self):
        self.assertEqual(len(scan([('root/',DIR,b''),('root/file',REG,b'x')])),2)

    def test_rejects_prefix_escape(self):
        for n in ('other/file','root/../file','/root/file', r'root\file','root//file'):
            with self.subTest(n=n),self.assertRaisesRegex(ValueError,'member path'):
                scan([(n,REG,b'x')])

    def test_type_mode(self):
        for mode in (stat.S_IFLNK|0o777,stat.S_IFCHR|0o600,REG|stat.S_ISUID):
            with self.subTest(mode=mode),self.assertRaisesRegex(ValueError,'member type'):
                scan([('root/file',mode,b'x')])

    def test_case_and_duplicate(self):
        for b in ('root/file','root/File'):
            with self.subTest(b=b),self.assertRaisesRegex(ValueError,'duplicate'):
                scan([('root/file',REG,b'x'),(b,REG,b'x')])

    def test_parent_leaf_collision(self):
        for parent in ('root/dir','root/Dir'):
            with self.subTest(parent=parent),self.assertRaisesRegex(ValueError,'parent conflict'):
                scan([(parent,REG,b''),('root/dir/file',REG,b'x')])

    def test_envelope(self):
        for spec in (Envelope('root',2,1),Envelope('root',1,2)):
            with self.subTest(spec=spec),self.assertRaisesRegex(ValueError,'envelope'):
                scan([('root/file',REG,b'x')],spec)

    def test_rejects_nonprivate_before_opening_file(self):
        with TemporaryDirectory() as d:
            p=Path(d); p.chmod(0o755)
            with self.assertRaisesRegex(ValueError,'nonprivate'):
                stage_archive(Path('/nonexistent'),p,'official-platform-tools_r37.0.3-linux.zip')

    def test_rejects_existing_tree_before_opening_file(self):
        with TemporaryDirectory() as d:
            p=Path(d); (p/'platform-tools').mkdir()
            with self.assertRaisesRegex(ValueError,'already present'):
                stage_archive(Path('/nonexistent'),p,'official-platform-tools_r37.0.3-linux.zip')
