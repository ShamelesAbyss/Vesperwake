import json
from pathlib import Path
import tempfile
import unittest

from lit_terrain_manifest import FIXTURES,load_lit_manifest,parse_lit_manifest

PIN="7"*40


def make():
    samples=("08200381","08001384","04052510","03030248")
    return dict(format="vesperwake-lit-atlas",version=1,source_commit=PIN,
                grids=[dict(name=n,seed="6",x=-2,y=5,samples=s*4) for n,s in zip(FIXTURES,samples)])


def read(doc,pin=PIN):
    return parse_lit_manifest(json.dumps(doc).encode(),pin)


class LitFixtureFormat(unittest.TestCase):
    def test_valid_and_pin(self):
        doc=make()
        got=read(doc)
        self.assertEqual(got.source_commit,PIN)
        self.assertEqual(len(got.sha256),64)
        self.assertEqual(got.grids[0].samples,bytes.fromhex("08200381"*4))
        with self.assertRaises(ValueError):
            read(doc,"8"*40)

    def test_reject_byte_codes(self):
        for prefix in ("07","06","09","0b","90","f8","AA","0"):
            with self.subTest(prefix=prefix):
                doc=make()
                doc["grids"][0]["samples"]=prefix+doc["grids"][0]["samples"][2:]
                with self.assertRaises(ValueError):
                    read(doc)

    def test_reject_shape_and_metadata(self):
        cases=(("seed","-0"),("seed","9223372036854775808"),("x",True),
               ("x",999997),("y",-97),("name",FIXTURES[2]))
        for k,v in cases:
            with self.subTest(key=k,value=v):
                doc=make()
                doc["grids"][0][k]=v
                with self.assertRaises(ValueError):
                    read(doc)
        doc=make()
        doc["grids"][1]["samples"]=doc["grids"][0]["samples"]
        with self.assertRaises(ValueError):
            read(doc)
        malformed=b'{"version":1,"version":1}'
        with self.assertRaises(ValueError):
            parse_lit_manifest(malformed,PIN)

    def test_regular_file_and_bounded(self):
        with tempfile.TemporaryDirectory() as f:
            root=Path(f)
            real=root/"atlas.json"
            real.write_bytes(json.dumps(make()).encode())
            self.assertEqual(load_lit_manifest(real,PIN).grids[0].seed,6)
            alias=root/"alias.json"
            alias.symlink_to(real)
            with self.assertRaises((ValueError,OSError)):
                load_lit_manifest(alias,PIN)
            real.write_bytes(b" "*4097)
            with self.assertRaises(ValueError):
                load_lit_manifest(real,PIN)
