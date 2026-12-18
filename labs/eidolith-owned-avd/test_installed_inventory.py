# SPDX-License-Identifier: Apache-2.0
from io import BytesIO
from pathlib import Path
import stat
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile, ZipInfo

from installed_inventory import compare_tree,descriptor,verify_installed
from stage_sdk import Envelope

VALID=b'<sdk:repository xmlns:sdk="urn:android"><localPackage path="emulator"><revision><major>37</major><minor>3</minor><micro>10</micro></revision></localPackage></sdk:repository>'


class Installed(unittest.TestCase):
    def setUp(self):
        t=TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.root=Path(t.name)
        self.metadata=self.root/"package.xml"
        self.metadata.write_bytes(VALID)
        exe=self.root/"emulator"
        exe.write_bytes(b'fake')
        exe.chmod(0o700)
        (self.root/"lib").mkdir()
        (self.root/"lib/libfake.so").write_bytes(b'test')

    def cmp(self):
        mem=BytesIO()
        with ZipFile(mem,'w') as z:
            for name,body,permissions in (('emulator/emulator',b'fake',0o755),
                                           ('emulator/lib/libfake.so',b'test',0o644)):
                e=ZipInfo(name); e.create_system=3
                e.external_attr=(stat.S_IFREG|permissions)<<16
                z.writestr(e,body)
        with ZipFile(mem) as z:
            return compare_tree(self.root,z,Envelope('emulator',2,8))

    def test_exact_tree_and_descriptor(self):
        self.assertEqual(descriptor(self.metadata),(37,3,10))
        self.assertEqual(self.cmp(),2)

    def test_missing_descriptor(self):
        self.metadata.unlink()
        with self.assertRaises(FileNotFoundError): descriptor(self.metadata)

    def test_nonlocal_revision(self):
        for part in (VALID.replace(b'micro>10',b'micro>11'),VALID.replace(b'localPackage',b'remotePackage')):
            with self.subTest(part=part),self.assertRaises(ValueError):
                self.metadata.write_bytes(part)
                descriptor(self.metadata)

    def test_no_dtd(self):
        self.metadata.write_bytes(b'<!DOCTYPE repository>'+VALID)
        with self.assertRaisesRegex(ValueError,'SDK_DESCRIPTOR_XML'):
            descriptor(self.metadata)

    def test_changed_member_even_same_size(self):
        (self.root/"lib/libfake.so").write_bytes(b'faux')
        with self.assertRaisesRegex(ValueError,'SDK_MEMBER_HASH'):
            self.cmp()

    def test_extra_file(self):
        (self.root/"extra.txt").write_text("extra")
        with self.assertRaisesRegex(ValueError,'SDK_MEMBER_INVENTORY'):
            self.cmp()

    def test_missing_file(self):
        (self.root/"lib/libfake.so").unlink()
        with self.assertRaisesRegex(ValueError,'SDK_MEMBER_INVENTORY'):
            self.cmp()

    def test_reject_symlink(self):
        f=self.root/"lib/libfake.so"
        f.unlink()
        f.symlink_to(self.root/"emulator")
        with self.assertRaisesRegex(ValueError,'SDK_MEMBER_TYPE'):
            self.cmp()

    def test_nonexec_rejected(self):
        (self.root/"emulator").chmod(0o600)
        with self.assertRaisesRegex(ValueError,'SDK_MEMBER_MODE_OR_SIZE'):
            self.cmp()

    def test_archive_pin_cannot_be_replaced(self):
        p=self.root/"archive.zip"
        p.write_bytes(b'no')
        with self.assertRaisesRegex(ValueError,'SDK_ARCHIVE_PIN'):
            verify_installed(self.root,p)
