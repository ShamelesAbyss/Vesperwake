import unittest
from xml.etree.ElementTree import Element

from smoke_official_apk import launcher_anr_wait


class LauncherRecovery(unittest.TestCase):
    def setUp(self):
        self.title = Element("node", {"package":"android","resource-id":"android:id/alertTitle",
                                      "text":"Quickstep isn't responding"})
        self.wait = Element("node", {"package":"android","resource-id":"android:id/aerr_wait",
                                     "text":"Wait","enabled":"true","clickable":"true"})

    def test_accepts_system_quickstep_only(self):
        self.assertIs(self.wait,launcher_anr_wait([self.title,self.wait]))

    def test_rejects_game_anr_other_dialogs_and_ambiguous_controls(self):
        for title in ("Vesperwake isn't responding","Allow this action","Settings isn't responding"):
            other = Element("node",{**self.title.attrib,"text":title})
            self.assertIsNone(launcher_anr_wait([other,self.wait]))
        self.assertIsNone(launcher_anr_wait([self.title,self.wait,self.wait]))
        fake = Element("node",{**self.wait.attrib,"package":"com.shamelessabyss.vesperwake"})
        self.assertIsNone(launcher_anr_wait([self.title,fake]))
        self.assertIsNone(launcher_anr_wait([self.wait]))
