# SPDX-License-Identifier: Apache-2.0
import importlib.util
from pathlib import Path
import unittest

path=Path(__file__).resolve().parents[1]/"tools/stage_eidolith_canonical_intermediate.py"
spec=importlib.util.spec_from_file_location("fixture",path)
fixture=importlib.util.module_from_spec(spec)
spec.loader.exec_module(fixture)

class UnscaledChunkTest(unittest.TestCase):
    def test_canonical_atlas_and_destination_slot_coordinates(self):
        def signal(x,y):
            return bytes((x%251,y%251,(x*17+y*7)%251,255))
        bank=b"".join(signal(x,y) for y in range(360) for x in range(384))
        ids=[0,15,16,239,65,123,17,-1]*8
        pixel=fixture.chunk(ids,bank)
        for y in range(192):
            for x in range(192):
                id=ids[(y//24)*8+x//24]
                expected=(b"\0"*4 if id<0 else signal(id%16*24+x%24,id//16*24+y%24))
                where=(y*192+x)*4
                self.assertEqual(pixel[where:where+4],expected)
    def test_air_is_transparent_and_descriptor_bounds_are_enforced(self):
        bank=b"\xff"*(384*360*4)
        self.assertEqual(fixture.chunk([-1]*64,bank),b"\0"*(192*192*4))
        for bad in (-2,240,32767):
            with self.assertRaisesRegex(ValueError,"descriptor"):
                fixture.chunk([bad]+[0]*63,bank)
        with self.assertRaisesRegex(ValueError,"descriptor"):
            fixture.chunk([0]*63,bank)

if __name__=="__main__": unittest.main()
