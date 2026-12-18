# SPDX-License-Identifier: Apache-2.0
import unittest
from pathlib import Path
import sys
import xml.etree.ElementTree as ET
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'tools'))
from eidolith_candidate_consent_ui import PACKAGE, resolve

def structure(*nodes):
    root=ET.Element('hierarchy')
    for data in nodes:
        attrs={'package':PACKAGE,'enabled':'true','bounds':'[44,46][56,60]'}
        attrs.update(data)
        ET.SubElement(root,'node',attrs)
    return ET.tostring(root)

class CandidateControls(unittest.TestCase):
    def test_foreign_and_disabled_ignored(self):
        self.assertIsNone(resolve(structure({'package':'com.foreign','text':'Cancel'},
                                            {'enabled':'false','text':'Cancel'}),'cancel'))

    def test_only_exact_and_world_prefix(self):
        self.assertIsNone(resolve(structure({'text':'Cancel future consent'}),'cancel'))
        self.assertEqual(resolve(structure({'text':'Cancel'}),'cancel'),(50,53))
        self.assertEqual(resolve(structure({'content-desc':'Vesperwake world. Touch controls.'}),'world'),(50,53))

    def test_ambiguous_or_inactive_area_rejected(self):
        for nodes in [({'text':'Start check'},{'text':'Start check'}),({'text':'Start check','bounds':'[1,1][1,1]'},)]:
            with self.assertRaises(ValueError): resolve(structure(*nodes),'approve')

if __name__=='__main__':
    unittest.main()
