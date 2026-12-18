import unittest
from unittest.mock import patch
from tools import run_exact_same_root as r
from test_eidolith_home_focus import HOME,POWER,WINDOW

class Harness(unittest.TestCase):
    def fake(self, windows, outcome=None):
        calls=[]
        def run(argv, deadline, cap=0):
            calls.append(argv)
            if argv==["adb","devices"]: return "List of devices attached\nemulator-5554\tdevice\n"
            args=argv[4:]
            self.assertEqual(argv[:4],["adb","-s","emulator-5554","shell"])
            if args==["getprop","ro.build.version.sdk"]: return "35"
            if args==["getprop","ro.hardware"]: return "ranchu"
            if args==["getprop","ro.boot.qemu"]: return "1"
            if args==["/system/bin/cat","/proc/bus/input/devices"]: return "I: Bus=0006 Vendor=0001\n"
            if args==["getprop","ro.product.cpu.abi"]: return "x86_64"
            if args==["am","get-current-user"]: return "0"
            if args[:3]==["pm","list","instrumentation"]: return f"instrumentation:{r.TARGET} (target={r.PACKAGE})"
            if args[:3]==["cmd","package","resolve-activity"]: return HOME
            if args==["dumpsys","power"]: return POWER
            if args==["dumpsys","window","displays"]: return next(windows)
            self.assertEqual(args,["am","instrument","--user","0","-w","-r",r.TARGET])
            return outcome or ("EIDOLITH_SAME_ROOT: "+r.PASS+"\nINSTRUMENTATION_CODE: -1\n")
        return calls,run

    @patch.object(r.time,"sleep")
    def test_waits_for_matching_new_focus_and_instruments_once(self,_):
        changed=WINDOW.replace("8b4380f","8b4381f")
        calls,run=self.fake(iter((WINDOW,changed,changed)))
        self.assertEqual(r.qualify(run),r.PASS)
        self.assertEqual(sum(a[4:7]==["dumpsys","window","displays"] for a in calls),3)
        self.assertEqual(sum(a[4:6]==["am","instrument"] for a in calls),1)

    @patch.object(r.time,"sleep")
    def test_negative_does_not_bridge_good_samples(self,_):
        calls,run=self.fake(iter((WINDOW,WINDOW.replace("mCurrentFocus=Window","mCurrentFocus=Foo"),WINDOW,WINDOW)))
        self.assertEqual(r.qualify(run),r.PASS)
        self.assertEqual(sum(a[4:7]==["dumpsys","window","displays"] for a in calls),4)

    def test_unqualified_host_never_instruments(self):
        with patch.object(r,"two_fresh",return_value=False):
            calls,run=self.fake(iter(()))
            self.assertEqual(r.qualify(run),"HOME_NONPASS")
            self.assertFalse(any(a[4:6]==["am","instrument"] for a in calls))

    def test_result_gate_rejects_disagreement_and_duplicates(self):
        m="EIDOLITH_SAME_ROOT: "+r.PASS+"\n"
        self.assertEqual(r.result(m+"INSTRUMENTATION_CODE: 0\n"),"NONPASS_MALFORMED_RESULT")
        self.assertEqual(r.result(m+m+"INSTRUMENTATION_CODE: -1\n"),"NONPASS_MALFORMED_RESULT")
