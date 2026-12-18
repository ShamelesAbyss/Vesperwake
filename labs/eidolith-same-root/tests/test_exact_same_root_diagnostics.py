import contextlib
import io
import sys
import time
import unittest
from unittest.mock import patch
from tools import run_exact_same_root as r
import test_exact_same_root_host as fake_host


class FixedDiagnostics(unittest.TestCase):
    def check_fixed(self, phase, error, cause, match):
        calls, fake = fake_host.Harness.fake(self, iter(()))
        original = r.qualify
        def reader(argv,*rest):
            if match(argv):
                raise error
            return fake(argv,*rest)
        with patch.object(r,"qualify",side_effect=lambda:original(reader)):
            out=io.StringIO()
            with contextlib.redirect_stdout(out):
                self.assertEqual(r.main(),1)
        self.assertEqual(out.getvalue(),
            f"EIDOLITH_SAME_ROOT_HOST_PROBE: phase={phase} cause={cause}\n"
            "EIDOLITH_SAME_ROOT: NONPASS_HOST_TRANSPORT_OR_PIN\n")
        self.assertFalse(any(a[4:6]==["am","instrument"] for a in calls))

    def test_unchanged_error_with_inventory_nonzero(self):
        self.check_fixed("INPUT_INVENTORY",r.ReadFailure(r.Cause.EXIT_NONZERO),"EXIT_NONZERO",
            lambda a: a[4:]==["/system/bin/cat","/proc/bus/input/devices"])

    def test_inventory_reads_exact_rc_capable_shell_and_rejects_empty_or_noisy(self):
        inventory=["adb","-s","emulator-5554","shell","/system/bin/cat","/proc/bus/input/devices"]
        for payload in ("", "cat: permission denied", "I: Bus=000"):
            calls,fake=fake_host.Harness.fake(self, iter(()))
            def reader(argv, deadline, cap):
                if argv==inventory:
                    calls.append(argv)
                    self.assertEqual(cap,65_536)
                    return payload
                return fake(argv,deadline,cap)
            self.assertEqual(r.qualify(reader),"NONPASS_INPUT_INVENTORY")
            self.assertEqual(calls.count(inventory),1)
            self.assertFalse(any("exec-out" in a or a[4:6]==["am","instrument"] for a in calls))

    def test_missing_or_slow_adb_are_classified(self):
        self.check_fixed("SERIAL",FileNotFoundError("never print"),"IO",lambda a:a==["adb","devices"])
        self.check_fixed("SERIAL",TimeoutError("never print"),"DEADLINE",lambda a:a==["adb","devices"])

    def test_pinned_parser_rejects_bad_bytes_before_shell(self):
        with patch.object(r.Path,"read_bytes",return_value=b"wrong parser"):
            with self.assertRaises(r.TransportNonpass) as e:
                r.qualify(lambda *args: self.fail("read Android before digest"))
        self.assertEqual((e.exception.probe.value,e.exception.cause.value),("PIN","DIGEST"))

    def test_real_local_child_rc_cap_and_encoding(self):
        for fragment,cause,cap in (
            ("import sys;print('fake-ready');sys.exit(9)","EXIT_NONZERO",64),
            ("print('x'*100)","CAP",16),
        ):
            with self.assertRaises(r.TransportNonpass) as e:
                r.at(r.Probe.SERIAL,lambda:r.bounded([sys.executable,"-c",fragment],time.monotonic()+3,cap))
            self.assertEqual(e.exception.cause.value,cause)
        with self.assertRaises(r.TransportNonpass) as e:
            r.at(r.Probe.SERIAL,lambda:r.bounded([sys.executable,"-c","import sys;sys.stdout.buffer.write(bytes([255]))"],time.monotonic()+3))
        self.assertEqual(e.exception.cause.value,"ENCODING")
