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
        self.assertIsNone(resolve(structure({'text':'Cancel'}),'cancel'))
        self.assertEqual(resolve(structure({'content-desc':'Vesperwake world. Touch controls.'}),'world'),(50,53))

    def test_ambiguous_or_inactive_area_rejected(self):
        for nodes in [({'text':'EIDOLITH playability check'},{'text':'EIDOLITH playability check'}),
                      ({'text':'EIDOLITH playability check','bounds':'[1,1][1,1]'},)]:
            with self.assertRaises(ValueError): resolve(structure(*nodes),'entry')

    def dialog(self,cancel=None,approve=None,title=None,split=False):
        root=ET.Element('hierarchy')
        panel=ET.SubElement(root,'node',{'package':PACKAGE,'resource-id':'android:id/parentPanel'})
        other=ET.SubElement(root,'node',{'package':PACKAGE,'resource-id':'android:id/parentPanel'}) if split else panel
        def node(parent, **attrs):
            return ET.SubElement(parent,'node',{'package':PACKAGE,'enabled':'true','bounds':'[1,1][9,9]', **attrs})
        node(panel, text='Start a temporary EIDOLITH check?' if title is None else title)
        node(other, **{'text':'CANCEL','resource-id':'android:id/button2','clickable':'true',
                       'bounds':'[10,10][20,20]', **(cancel or {})})
        node(other, **{'text':'Start check','resource-id':'android:id/button1','clickable':'true',
                       'bounds':'[20,10][40,20]', **(approve or {})})
        return ET.tostring(root)

    def test_stock_material_case_and_exact_identity(self):
        xml=self.dialog()
        self.assertEqual(resolve(xml,'cancel'),(15,15))
        self.assertEqual(resolve(self.dialog(approve={'text':'START CHECK'}),'approve'),(30,15))

    def test_no_cross_panel_or_wrong_title_or_swapped_ids(self):
        self.assertIsNone(resolve(self.dialog(split=True),'cancel'))
        self.assertIsNone(resolve(self.dialog(title='Quit this app?'),'cancel'))
        self.assertIsNone(resolve(self.dialog(cancel={'resource-id':'android:id/button1'},
                                              approve={'resource-id':'android:id/button2'}),'approve'))

    def test_other_package_hidden_not_clickable_and_label_mismatch(self):
        self.assertIsNone(resolve(self.dialog(cancel={'package':'android'}),'approve'))
        self.assertIsNone(resolve(self.dialog(cancel={'visible-to-user':'false'}),'cancel'))
        self.assertIsNone(resolve(self.dialog(cancel={'clickable':'false'}),'cancel'))
        self.assertIsNone(resolve(self.dialog(approve={'text':'Start later'}),'cancel'))

    def test_duplicate_alert_choice_is_failure(self):
        root=ET.fromstring(self.dialog())
        panel=root.find('node')
        ET.SubElement(panel, 'node', panel.findall('node')[1].attrib)
        with self.assertRaises(ValueError): resolve(ET.tostring(root),'cancel')

    def test_copy_disabled_and_explicit_confirmation_are_distinct(self):
        t={'text':'Copy trial receipt','clickable':'true'}
        inert=structure({**t,'enabled':'false'})
        self.assertEqual(resolve(inert,'copy_disabled'),(50,53))
        self.assertIsNone(resolve(inert,'copy'))
        self.assertIsNone(resolve(inert,'copied'))
        self.assertEqual(resolve(structure(t),'copy'),(50,53))
        self.assertIsNone(resolve(structure({**t,'clickable':'false'}),'copy'))
        success=structure({'text':'Trial receipt copied','clickable':'true'})
        self.assertEqual(resolve(success,'copied'),(50,53))
        self.assertIsNone(resolve(success,'copy'))
        self.assertIsNone(resolve(structure({'text':'Trial receipt copied','package':'com.foreign',
                                            'clickable':'true'}),'copied'))
        self.assertIsNone(resolve(structure({'text':'Trial receipt copied','clickable':'false'}),'copied'))

if __name__=='__main__':
    unittest.main()
