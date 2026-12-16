import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from terrain_atlas_manifest import load_manifest,parse_manifest
from vulkan_atlas_capture import GRIDS,png_from_readback

PIN="0123456789abcdef0123456789abcdef01234567"


def sample():
    return dict(format="vesperwake-terrain-grid",version=1,source_commit=PIN,grids=[
        dict(key=f"fixture_{i}",seed=("-9223372036854775808","9223372036854775807","0","6")[i],
             x=(-999999,999996,14,15)[i],y=(-96,124,4,4)[i],
             stage=("natural","earned-edit")[i%2],tiles=bytes(map(int,grid)).hex())
        for i,grid in enumerate(GRIDS)])


def raw(fixture):
    return json.dumps(fixture,separators=(",",":")).encode()


class TerrainManifestChecks(unittest.TestCase):
    def test_positive_format_and_provenance(self):
        data=raw(sample())
        result=parse_manifest(data,PIN)
        self.assertEqual(tuple(g.tiles for g in result.grids),tuple(bytes(map(int,g)) for g in GRIDS))
        self.assertEqual([g.seed for g in result.grids],[-(1<<63),(1<<63)-1,0,6])
        self.assertEqual(result.source_commit,PIN)
        self.assertIn(b"DeclaredSourceCommit\0"+PIN.encode(),png_from_readback(bytes(16384),result))
        self.assertNotIn(b"DeclaredSourceCommit",png_from_readback(bytes(16384)))

    def test_reject_shape_identity_version_and_tags(self):
        for field,value in [("version",True),("version",2),("version","1"),("format","path"),
                            ("source_commit","a"*40),("source_commit",PIN.upper()),("source_commit",None),
                            ("grids",[]),("grids",sample()["grids"]*2),("tags",[])]:
            with self.subTest(field=field,value=value):
                data=sample(); data[field]=value
                with self.assertRaises(ValueError): parse_manifest(raw(data),PIN)
        with self.assertRaises(ValueError): parse_manifest(raw(sample()),PIN[:8])

    def test_grid_bounds_unknown_and_duplicates(self):
        invalid=[("key","A"),("key","foo__bar"),("key","../foo"),("key","a"*41),("key","fixture_1"),
                ("seed","06"),("seed","-0"),("seed","+6"),("seed",6),("seed","9223372036854775808"),
                ("seed","-9223372036854775809"),("x",-1000000),("x",999997),("y",-97),("y",125),
                ("x",True),("x",5.0),("stage","guessed"),("stage",[]),("tiles","00"*15),
                ("tiles","00"*17),("tiles","ff"*16),("tiles","06"*16),("tiles","0A"*16),
                ("tiles",sample()["grids"][1]["tiles"]),("command","ignore")]
        for field,value in invalid:
            with self.subTest(field=field,value=value):
                data=sample(); data["grids"][0][field]=value
                with self.assertRaises(ValueError): parse_manifest(raw(data),PIN)

    def test_switchback_opt_in_and_exact_paid_lineage(self):
        grids=("03000000030000000303000003030303","03000000030000000300000003030303",
               "03000000030300000303030003030303","03000000030300000303030003030303")
        keys=("step_before_cut","step_materials_earned","step_built","step_reopened")
        def switchback():
            data=sample()
            data["grids"]=[dict(key=key,seed="-117",x=0,y=19,stage="earned-edit",tiles=tiles)
                           for key,tiles in zip(keys,grids)]
            return data
        exact=switchback()
        with self.assertRaises(ValueError):
            parse_manifest(raw(exact),PIN)
        with self.assertRaises(ValueError):
            parse_manifest(raw(sample()),PIN,switchback_reopen=True)
        checked=parse_manifest(raw(exact),PIN,switchback_reopen=True)
        self.assertEqual(checked.grids[2].tiles,checked.grids[3].tiles)
        for i,key,value in [(0,"key","wrong_order"),(1,"seed","-118"),(1,"x",1),(1,"y",18),
                            (1,"tiles",grids[0]),(2,"tiles",grids[1]),(3,"tiles",grids[0])]:
            with self.subTest(i=i,key=key,value=value):
                bad=switchback()
                bad["grids"][i][key]=value
                with self.assertRaises(ValueError):
                    parse_manifest(raw(bad),PIN,switchback_reopen=True)

    def test_malformed_json(self):
        correct=raw(sample())
        for data in [b"", b"x"*4097,b"\xff",correct+b"{}",b"["*1000+b"]"*1000,
                     correct.replace(b'"version":1',b'"version":1,"version":1'),
                     correct.replace(b'"stage":"natural"',b'"stage":"natural","stage":"natural"',1),
                     correct.replace(b'"version":1',b'"version":NaN')]:
            with self.subTest(data=data[:60]):
                with self.assertRaises(ValueError): parse_manifest(data,PIN)

    def test_bounded_regular_file(self):
        with tempfile.TemporaryDirectory() as folder:
            p=Path(folder)/"manifest.json"; p.write_bytes(raw(sample()))
            self.assertEqual(load_manifest(p,PIN).source_commit,PIN)
            if hasattr(os,"O_NOFOLLOW"):
                link=p.with_name("alias.json")
                link.symlink_to(p.name)
                with self.assertRaises(OSError):
                    load_manifest(link,PIN)
            p.write_bytes(b"x"*4097)
            with self.assertRaises(ValueError): load_manifest(p,PIN)
            if hasattr(os,"mkfifo"):
                fifo=Path(folder)/"fifo"; os.mkfifo(fifo)
                with self.assertRaises(ValueError): load_manifest(fifo,PIN)

    def test_bad_manifest_blocks_driver_and_output(self):
        with tempfile.TemporaryDirectory() as folder:
            p=Path(folder); fixture=p/"invalid.json"; fixture.write_bytes(b"{}")
            expected=p/"no-output.png"
            run=subprocess.run([sys.executable,str(Path(__file__).with_name("vulkan_atlas_capture.py")),
                                str(p/"nonexistent-driver"),str(p/"nonexistent-shader"),str(expected),
                                "--manifest",str(fixture),"--expect-source",PIN],
                                capture_output=True,timeout=3)
            self.assertEqual(run.returncode,2)
            self.assertIn(b"unexpected terrain manifest fields",run.stderr)
            self.assertFalse(expected.exists())


if __name__=="__main__":
    unittest.main()
