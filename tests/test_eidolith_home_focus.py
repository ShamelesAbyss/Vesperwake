# SPDX-License-Identifier: Apache-2.0
import unittest

from tools.check_eidolith_home_focus import ready

HOME = "priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=true\n" \
       "com.android.launcher3/.uioverrides.QuickstepLauncher\n"
POWER = "POWER MANAGER (dumpsys power)\n  mWakefulness=Awake\n  mWakefulnessChanging=false\n"
WINDOW = """Display: mDisplayId=0 (organized)
  mCurrentFocus=Window{8b4380f u0 com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher}
  mFocusedApp=ActivityRecord{333598b u0 com.android.launcher3/.uioverrides.QuickstepLauncher t7}
  mAppTransitionState=APP_STATE_IDLE
  mNextAppTransition=TRANSIT_NONE
"""


class HomeFocus(unittest.TestCase):
    def test_healthy_resolved_home(self):
        self.assertTrue(ready(HOME, POWER, WINDOW))
        # Some API35 snapshots do not dump the optional legacy transition flags.
        self.assertTrue(ready(HOME, POWER, WINDOW.split("  mAppTransitionState=")[0]))

    def test_stock_home_only_during_sdk_setup_transition(self):
        stock = "com.android.launcher3/.uioverrides.QuickstepLauncher"
        setup_component = "com.android.sdksetup/.DefaultActivity"
        setup = HOME.replace(stock, setup_component)
        setup_window = WINDOW.replace(
            "com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher",
            "com.android.sdksetup/com.android.sdksetup.DefaultActivity").replace(stock, setup_component)
        states = [(setup, setup_window), (setup, WINDOW), (HOME, WINDOW), (HOME, WINDOW)]
        self.assertEqual([ready(home, POWER, windows) for home, windows in states], [False, False, True, True])

    def test_api35_companion_display_dumps(self):
        idle = """  Display: mDisplayId=7
  mCurrentFocus=null
  mFocusedApp=null
"""
        self.assertTrue(ready(HOME, POWER, WINDOW + idle))
        self.assertTrue(ready(HOME, POWER, idle + WINDOW))
        self.assertFalse(ready(HOME, POWER, WINDOW + idle.replace("=7", "=0")))
        self.assertFalse(ready(HOME, POWER, WINDOW + idle + idle))
        self.assertFalse(ready(HOME, POWER, WINDOW + idle.replace(
            "mCurrentFocus=null", "mCurrentFocus=Window{ae10 u0 NotificationShade}")))
        self.assertFalse(ready(HOME, POWER, WINDOW + idle.replace(
            "mFocusedApp=null", "mFocusedApp=ActivityRecord{ae10 u0 com.android.settings/.FallbackHome t8}")))
        self.assertFalse(ready(HOME, POWER, WINDOW + "  Display: mDisplayId=7\n"))
        self.assertFalse(ready(HOME, POWER, WINDOW.split("\n", 1)[1]))

    def test_missing_focus_and_system_interruption(self):
        focus_line = WINDOW.splitlines()[1]
        invalid = {
            "null": WINDOW.replace(focus_line, "  mCurrentFocus=null"),
            "different package": WINDOW.replace(focus_line, "  mCurrentFocus=Window{770a u0 com.android.settings/.FallbackHome}"),
            "ANR": WINDOW.replace(focus_line, "  mCurrentFocus=Window{ae10 u0 Application Not Responding: com.android.launcher3}"),
            "keyguard": WINDOW.replace(focus_line, "  mCurrentFocus=Window{a01 u0 NotificationShade}"),
            "not resolved class": WINDOW.replace("com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher",
                                                "com.android.launcher3/.AlternateHome"),
            "transition": WINDOW.replace("APP_STATE_IDLE", "APP_STATE_RUNNING"),
            "queued transition": WINDOW.replace("TRANSIT_NONE", "TRANSIT_ACTIVITY_OPEN"),
            "other user": WINDOW.replace(" u0 ", " u10 "),
            "ambiguous focus": WINDOW + "\n" + focus_line,
            "application mismatch": WINDOW.replace(" t7}", " t7 finishing}"),
        }
        for name, snapshot in invalid.items():
            with self.subTest(name=name):
                self.assertFalse(ready(HOME, POWER, snapshot))

    def test_power_and_resolution_fail_closed(self):
        for power in ("", POWER.replace("Awake", "AwakeSoon"), POWER.replace("Awake", "Asleep"),
                      POWER.replace("false", "true"), POWER + "\nmWakefulness=Awake\n"):
            self.assertFalse(ready(HOME, power, WINDOW))
        self.assertFalse(ready("No activity found", POWER, WINDOW))
        self.assertFalse(ready(HOME + "com.other.launcher/.Home\n", POWER, WINDOW))


if __name__ == "__main__":
    unittest.main()
