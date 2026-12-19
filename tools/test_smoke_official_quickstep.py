# SPDX-License-Identifier: Apache-2.0
import unittest
import xml.etree.ElementTree as ET
from smoke_official_apk import GuestLauncherAnr, reject_quickstep_anr

def make(package, resource, text=""):
    return ET.Element("node", {"package": package, "resource-id": resource, "text": text})

class QuickstepClassification(unittest.TestCase):
    def test_system_quickstep_alert_is_a_terminal_infrastructure_failure(self):
        title = make("android", "android:id/alertTitle", "Quickstep isn't responding")
        close = make("android", "android:id/aerr_close")
        self.assertFalse(issubclass(GuestLauncherAnr, RuntimeError))
        with self.assertRaisesRegex(GuestLauncherAnr, "emulator blocked"):
            reject_quickstep_anr([title, close])

    def test_near_misses_keep_the_regular_app_checks(self):
        title = make("android", "android:id/alertTitle", "Quickstep isn't responding")
        close = make("android", "android:id/aerr_close")
        for nodes in (
            [], [title], [close],
            [make("android", "android:id/alertTitle", "Vesperwake isn't responding"), close],
            [make("com.shamelessabyss.vesperwake", "android:id/alertTitle", title.get("text")), close],
            [title, make("other.package", "android:id/aerr_close")],
        ):
            with self.subTest(nodes=nodes):
                reject_quickstep_anr(nodes)
