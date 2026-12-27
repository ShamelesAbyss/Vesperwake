# SPDX-License-Identifier: Apache-2.0
import json
import unittest
from unittest.mock import patch
from xml.etree import ElementTree as ET
from fold_snapshot import parse, read_visible, PKG, LIMIT

def xml(text, pkg=PKG):
    root = ET.Element("hierarchy")
    ET.SubElement(root,"node",package=pkg,text=text)
    ET.SubElement(root,"node",package=PKG,text="Private name")
    return ET.tostring(root)

ROW = ("Latest  ·  1450 × 2050 at 120 Hz\n760 intervals  ·  4 over 50 ms\n"
       "Longest 201 ms  ·  Peak heat Moderate\nUnchanged Vulkan counter  6\n")
HEAPS = "Heap now  ·  JVM 29 MiB  ·  Native 55 MiB"

class SnapshotTests(unittest.TestCase):
    def test_two_views(self):
        data = xml(ROW+ROW.replace("Latest","Previous").replace("1450","720")+HEAPS)
        out = parse(data+b"UI hierarchy dumped")
        self.assertTrue(out["different_dimensions"])
        self.assertEqual(out["latest"]["over_50ms"],4)
        self.assertEqual(out["previous"]["width"],720)
        self.assertEqual(out["heap_mib"]["native"],55)
        self.assertNotIn("Private",json.dumps(out))

    def test_only_previous_after_resize(self):
        out = parse(xml(ROW.replace("Latest","Previous")+HEAPS))
        self.assertEqual(out["previous"]["intervals"],760)
        self.assertNotIn("latest",out)
        self.assertNotIn("different_dimensions",out)
        self.assertEqual(out["heap_mib"]["managed"],29)

    def test_context_counts_can_span_several_views(self):
        row = ("720 × 1200  ·  120 Hz display\nThermal status  ·  Light\n"
               "Callbacks  ·  2 samples\nMedian 8 ms   ·   p95 9 ms\n"
               "Biome crossings  2   ·   Gaps over 50 ms within 400 ms  3\n"
               "Terrain surveys  457   ·   Over budget  5")
        out = parse(xml(row))
        self.assertEqual(out["biome"],{"crossings":2,"gaps_over_50ms_within_400ms":3})
        self.assertEqual(out["terrain"],{"surveys":457,"over_budget":5})

    @patch("fold_snapshot.subprocess.run")
    def test_refuse_ambiguous_focus(self,run):
        focus = f"mCurrentFocus=Window{{abc u0 {PKG}/.Main}}"
        other = "mCurrentFocus=Window{def u0 other.app/.Main}"
        for value in (focus+"\n  "+other,focus+"\nmCurrentFocus=null",
                      focus.replace("u0 ","u0 other.app/.Main "), "title "+focus):
            run.reset_mock()
            run.return_value.stdout = value.encode()
            with self.assertRaises(ValueError):
                read_visible("test-device")
            self.assertEqual(run.call_count,1)

    def test_rate_only(self):
        old = ROW.replace("Latest","Previous").replace("120 Hz","60 Hz")
        self.assertFalse(parse(xml(ROW+old+HEAPS))["different_dimensions"])

    def test_recent(self):
        row = ("1400 × 2000  ·  60 Hz display\nThermal status  ·  Normal\n"
               "Callbacks  ·  240 samples\nMedian 16 ms   ·   p95 250+ ms")
        self.assertEqual(parse(xml(row))["recent"]["p95_ms"],"250+")
        with self.assertRaises(ValueError):
            parse(xml(row.replace("240","241")))

    def test_refusals(self):
        for data in [xml(ROW,"another.app"),xml(ROW.replace("760","2")),xml(ROW+ROW),
                     xml("Worlds"),b"X"*(LIMIT+1),b"<!DOCTYPE html>"]:
            with self.assertRaises(ValueError):
                parse(data)

    @patch("fold_snapshot.subprocess.run")
    def test_no_dump_for_wrong_foreground(self,run):
        run.return_value.stdout = b"mCurrentFocus=Window{111 u0 another.app/.Main}"
        with self.assertRaises(ValueError):
            read_visible("testing")
        self.assertEqual(run.call_count,1)
        self.assertNotIn("uiautomator",run.call_args.args[0])

    @patch("fold_snapshot.subprocess.run")
    def test_foreground_capture_exports_only_counters(self,run):
        class Reply:
            def __init__(self,data): self.stdout=data
        focus=Reply(f"mCurrentFocus=Window{{abc u0 {PKG}/.Main}}".encode())
        run.side_effect=[focus,Reply(xml(ROW+HEAPS)),focus]
        out=read_visible("serial-never-exported")
        self.assertEqual(out["latest"]["peak_thermal"],"Moderate")
        self.assertNotIn("serial-never-exported",json.dumps(out))
        self.assertNotIn("Private",json.dumps(out))
        self.assertEqual(run.call_count,3)
        self.assertEqual(run.call_args_list[1].args[0][-4:],
                         ["exec-out","uiautomator","dump","/dev/tty"])

    @patch("fold_snapshot.subprocess.run")
    def test_focus_lost(self,run):
        class Reply:
            def __init__(self,data): self.stdout=data
        focus=Reply(f"mCurrentFocus=Window{{abc u0 {PKG}/.Main}}".encode())
        run.side_effect=[focus,Reply(xml(ROW)),Reply(b"mCurrentFocus=null")]
        with self.assertRaises(ValueError):
            read_visible("testing")
        self.assertEqual(run.call_count,3)
