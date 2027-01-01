import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import Mock, call, patch

from nightfall_upgrade import exercise, install_official, installed_version, hud_style, require_hand, inspect_hearth, inspect_house_plan, mine_behind, read_field, survey_summary
from smoke_official_apk import read_stock, select_setting, close_keyboard, enter_hero_name, verified_discovery_row

from verify_nightfall_upgrade import compare, CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL, SQUALL, HEDGEROW, HOMEWARD, WINDFALL, DIPTYCH, THIMBLEWICK, GABLE, FOXGLOVE, BUTTONWOOD, GILLSONG, SPINDRIFT, SILKSTEP, MARQUETRY, SHUTTLE, PASTERN, upgrade_target, PKG, OWNER_CERT, NATIVE_RELEASE_MEMBER


class ViewportTests(unittest.TestCase):
    def test_real_exercise_routes_pastern_to_its_modern_installer(self):
        class BaselineReached(Exception):
            pass
        old, final = Path("old.apk"), Path("final.apk")
        args = SimpleNamespace(previous=old, apk=final, source_commit="f"*40, workflow_run="1")
        adb = Mock(return_value="x86_64,arm64-v8a")
        with patch("nightfall_upgrade.digest", return_value=PASTERN), patch(
                "nightfall_upgrade.install_official", side_effect=BaselineReached) as install:
            with self.assertRaises(BaselineReached):
                exercise(args, adb, *(Mock() for _ in range(8)))
        install.assert_called_once_with(adb, old, 132, replacing=False)

    def test_pastern_to_last_lantern_installs_real_version_names_in_place(self):
        old, final = Path("old.apk"), Path("final.apk")
        uid = f"package:{PKG} uid:10123"
        baseline_info = "versionCode=132 minSdk=26\nversionName=0.0.132"
        candidate_info = "versionCode=133 minSdk=26\nversionName=0.1.0"
        adb = Mock(side_effect=["Success", baseline_info, uid, "Success", candidate_info, uid])
        self.assertEqual(install_official(adb, old, 132), uid)
        self.assertEqual(install_official(adb, final, upgrade_target(PASTERN, 132), replacing=True), uid)
        self.assertEqual([c for c in adb.call_args_list if c.args[0]=="install"],
                         [call("install", old, limit=150), call("install", "-r", final, limit=150)])
        mismatched = Mock(side_effect=["Success", "versionCode=133 minSdk=26\nversionName=0.0.133"])
        with self.assertRaisesRegex(RuntimeError, "Wrong installed game version"):
            install_official(mismatched, final, 133, replacing=True)

    @patch("nightfall_upgrade.time.sleep")
    def test_pastern_baseline_mining_uses_modern_jump_dock(self, _):
        wait = Mock(return_value={"bounds":"[0,0][100,100]"})
        adb = Mock()
        mine_behind(PASTERN, adb, wait, Mock(side_effect=[{"Moss":0},{"Moss":1}]), radial=True)
        self.assertEqual(wait.call_args_list,[call("Vesperwake world",prefix=True), call("Jump"), call("Use")])

    def test_hand_needs_live_game_hold_and_visible_bounds(self):
        hand = {"package": PKG, "class": "android.widget.Button", "enabled": "true",
                "clickable": "true", "long-clickable": "true", "bounds": "[10,20][60,70]",
                "content-desc": "Interact · Set home"}
        require_hand(hand)
        require_hand({**hand, "content-desc": "Interact"})
        for key, value in (("class", "android.widget.TextView"), ("package", "android"),
                           ("enabled", "false"), ("clickable", "false"), ("long-clickable", "false"),
                           ("content-desc", "Interaction"), ("content-desc", "Interact · "),
                           ("bounds", "[0,0][0,0]")):
            with self.assertRaises(RuntimeError):
                require_hand({**hand, key: value})

    def test_hud_reads_saved_profile_before_reselection(self):
        for scope in ("Compact", "Unfolded"):
            title = "Expanded · " + scope + " layout"
            wait, tap, setting, capture = Mock(return_value={"text":title}), Mock(), Mock(), Mock()
            wait.side_effect = [{"text":"Standard · "+scope+" layout"}, {"text":title}]
            saved = hud_style(wait,tap,setting,capture)
            wait.side_effect = None
            self.assertEqual(saved,title)
            hud_style(wait,tap,setting,capture,saved)
            self.assertEqual(setting.call_args_list,[call("HUD style"),call("Expanded"),call("HUD style")])
            self.assertEqual(tap.call_args_list,[call("Pause"),call("Apply"),call("Pause"),call("Cancel")])
            self.assertEqual(capture.call_args_list,[call("v30-hud",profile=title),call("v30-hud-return",profile=title)])
            for invalid in ("Minimal · Compact layout", "Expanded · Extra", "Expanded · " +
                            ("Compact" if scope=="Unfolded" else "Unfolded") + " layout"):
                wait.return_value = {"text": invalid}
                with self.assertRaises(RuntimeError):
                    hud_style(wait,tap,setting,capture,saved)

    def test_waykeeper_never_reapplies_the_pre_upgrade_hud(self):
        for scope in ("Compact", "Unfolded"):
            title = "Expanded · " + scope + " layout"
            wait, tap, setting, capture = Mock(return_value={"text":title}), Mock(), Mock(), Mock()
            hud_style(wait,tap,setting,capture,title,version=31,upgraded=True)
            hud_style(wait,tap,setting,capture,title,version=31)
            self.assertEqual(setting.call_args_list,[call("HUD style")]*2)
            self.assertEqual(tap.call_args_list,[call("Pause"),call("Cancel")]*2)
            self.assertEqual(capture.call_args_list,[call("v31-hud",profile=title),call("v31-hud-return",profile=title)])
            wait.return_value = {"text": "Standard · " + scope + " layout"}
            with self.assertRaises(RuntimeError):
                hud_style(wait,tap,setting,capture,title,version=31,upgraded=True)
            self.assertNotIn(call("Expanded"),setting.call_args_list)

    def test_hud_rejects_noop_or_different_display(self):
        for states in (["Expanded · Compact layout"], ["Standard · Compact layout", "Expanded · Unfolded layout"]):
            wait = Mock(side_effect=[{"text":text} for text in states])
            capture=Mock()
            with self.assertRaises(RuntimeError):
                hud_style(wait,Mock(),Mock(),capture)
            capture.assert_not_called()

    @patch("smoke_official_apk.time.sleep")
    def test_wait_for_a_stable_world_editor_after_one_tap(self, _):
        label = "World name, optional"
        target = {"content-desc": label, "class": "android.widget.EditText",
                  "package": "com.shamelessabyss.vesperwake", "enabled": "true",
                  "focused": "true", "bounds": "[20,10][80,70]", "text": "World 1"}
        blank = dict(target, text="")
        adb = Mock()
        feeds = Mock(side_effect=[[target], [target], [dict(target, focused="false")],
                                  [blank], RuntimeError("incomplete tree"), [blank],
                                  [dict(blank, package="android")], [blank],
                                  [dict(blank, bounds="[20,15][80,75]")], [blank], [blank]])
        select_setting(adb, feeds, label)
        self.assertEqual(feeds.call_count, 11)
        adb.assert_called_once_with("shell", "input", "tap", 50, 40)
        for text in ("lStarfal", "Starfall", "Star"):
            with self.assertRaisesRegex(RuntimeError, "Unexpected initial"):
                select_setting(adb, Mock(side_effect=[[target], [dict(target, text=text)]]), label)
        self.assertEqual(adb.call_args_list, [call("shell", "input", "tap", 50, 40)]*4)
        with patch("smoke_official_apk.time.monotonic", side_effect=[0, 1, 2, 66]):
            with self.assertRaisesRegex(RuntimeError, "No stable focus"):
                select_setting(adb, Mock(return_value=[target]), label)
        self.assertEqual(adb.call_count, 5)

    @patch("smoke_official_apk.time.sleep")
    def test_last_scroll_is_seen_once(self, _):
        pane=[{"class":"android.widget.ScrollView","scrollable":"true","bounds":"[0,10][300,310]"}]
        target=[{"text":"HUD style","enabled":"true","bounds":"[10,10][90,70]"}]
        for last in (target,pane):
            adb=Mock()
            feeds=Mock(side_effect=[pane]*5+[last])
            if last==pane:
                with self.assertRaises(RuntimeError):
                    select_setting(adb,feeds,"HUD style")
            else:
                select_setting(adb,feeds,"HUD style")
                self.assertEqual(adb.call_args_list[-1],call("shell","input","tap",50,40))
            self.assertEqual(feeds.call_count,6)
            self.assertEqual(sum(c.args[2]=="swipe" for c in adb.call_args_list),5)

    @patch("smoke_official_apk.time.sleep")
    def test_hotbar_requires_one_complete_read(self, _):
        counts={"Earth":1,"Stone":2,"Moss":3,"Lumen":0}
        complete=[{"content-desc":f"{k}, {v} available"} for k,v in counts.items()]
        retry=RuntimeError("Android UI hierarchy did not settle")
        self.assertEqual(read_stock(Mock(side_effect=[retry,complete])),counts)
        for frames in ([retry]*3+[complete], [RuntimeError("Game ANR"),complete],
                       [complete[:2],complete[2:],complete]):
            with self.assertRaises(RuntimeError):
                read_stock(Mock(side_effect=frames))

    def test_disposable_launcher_wait_cannot_hide_a_game_anr(self):
        from xml.etree import ElementTree as ET
        from smoke_official_apk import launcher_wait
        root = ET.Element("hierarchy")
        title = ET.SubElement(root, "node", {"package":"android", "resource-id":"android:id/alertTitle",
                                               "text":"Pixel Launcher isn't responding"})
        wait = ET.SubElement(root, "node", {"package":"android", "resource-id":"android:id/aerr_wait",
                                              "text":"Wait", "enabled":"true", "clickable":"true"})
        self.assertIs(launcher_wait(root), wait)
        self.assertIsNone(launcher_wait(root, count=1, elapsed=4.99))
        self.assertIs(launcher_wait(root, count=1, elapsed=5), wait)
        self.assertIsNone(launcher_wait(root, count=2, elapsed=35))
        for node, field, bad in [(title, "text", "Vesperwake isn't responding"),
                                 (title, "package", PKG), (wait, "resource-id", "android:id/aerr_close"),
                                 (wait, "text", "Close app"), (wait, "enabled", "false"),
                                 (wait, "clickable", "false")]:
            old = node.get(field)
            node.set(field, bad)
            self.assertIsNone(launcher_wait(root))
            self.assertIsNone(launcher_wait(root, count=1, elapsed=8))
            node.set(field, old)
        root.append(ET.Element("node", wait.attrib.copy()))
        self.assertIsNone(launcher_wait(root))

    def test_real_android_xml_attributes(self):
        from xml.etree import ElementTree as ET
        summary = "Surface preview. 8 biomes  ·  ≈25% water  ·  Tap to inspect. Select a sample."
        xml = ET.Element("node", {"content-desc":summary, "text":"", "enabled":"true"})
        self.assertEqual(survey_summary(Mock(return_value=xml)), summary)
        row = ET.fromstring('<node enabled="true" text="Rebuilds 2" bounds="[40,50][400,150]" />')
        adb = Mock()
        self.assertEqual(read_field(lambda:[row],adb,"Rebuilds",prefix=True).get("text"), "Rebuilds 2")
        adb.assert_not_called()

    @patch("nightfall_upgrade.time.sleep")
    def test_report_only_scrolls_in_the_pane(self, _):
        pane = {"class":"android.widget.ScrollView","scrollable":"true","bounds":"[60,100][340,700]"}
        row = {"text":"Rebuilds   2","enabled":"true","bounds":"[80,300][280,400]"}
        adb = Mock()
        nodes = Mock(side_effect=[RuntimeError("rotating"),[pane],[pane,row]])
        self.assertIs(read_field(nodes,adb,"Rebuilds",prefix=True),row)
        adb.assert_called_once_with("shell","input","swipe",200,580,200,300,400)
        adb.reset_mock()
        with self.assertRaisesRegex(RuntimeError, "Missing report"):
            read_field(lambda:[pane],adb,"Display and pacing")
        self.assertEqual(adb.call_count,5)


class HearthViewTests(unittest.TestCase):
    def test_paths_have_an_exact_version_boundary(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(114), "First steps · The Chime")
        self.assertEqual(journal_button(115), "The open trail")

    guide = ("Set home in a cabin, then open Market inside and enter Loft. "
             "Stow timber to welcome Wick, Ivy and Bran. Wick sells lamps. Ivy heals. Bran buys logs. "
             "At home, open Pack → Shop for their commissions. Each takes a turn offering a better price.")

    def visit(self, guide, stall):
        from xml.etree import ElementTree as ET
        def row(label):
            return ET.Element("node", {"bounds":"[24,40][320,100]", "enabled":"true", "text":label})
        adb, tap, setting, capture = Mock(), Mock(), Mock(), Mock()
        wait = Mock(side_effect=lambda label, **kwargs: row(stall if label=="0 copper" else label))
        inspect_hearth(adb, wait, tap, setting, lambda:[row(guide)], capture)
        self.assertEqual(setting.call_args_list, [call("First steps · The Chime"), call("Field guide"), call("Shop")])
        adb.assert_called_once_with("shell", "input", "keyevent", "KEYCODE_BACK")
        tap.assert_called_once_with("Back")
        wait.assert_any_call("Open Market")
        self.assertEqual(capture.call_args_list, [call("v28-lantern-house", hero="Lark", guide=guide),
                                                  call("v28-shop", hero="Lark", stall=stall)])

    def test_reads_both_market_states_without_spending(self):
        for status in ("Visit the stall on solid ground to trade.", "In reach  ·  4 earth pairs  ·  7 lamps"):
            self.visit(self.guide, "0 copper   ·   " + status)

    def test_incomplete_guidance_or_stale_shop_fails(self):
        with self.assertRaisesRegex(RuntimeError, "commission guidance"):
            self.visit(self.guide.split(" At home")[0], "")
        for stale in ("1 copper   ·   In reach  ·  4 earth pairs  ·  7 lamps",
                      "0 copper   ·   Stall unavailable", "0 copper   ·   In reach"):
            with self.subTest(stale=stale), self.assertRaisesRegex(RuntimeError, "Market reading"):
                self.visit(self.guide, stale)


class KinrootViewTests(unittest.TestCase):
    def plan(self, site):
        from xml.etree import ElementTree as ET
        def row(label):
            return ET.Element("node", {"bounds":"[8,22][298,91]", "enabled":"true", "text":label})
        tap, setting, capture = Mock(), Mock(), Mock()
        wait = Mock(side_effect=lambda label, **kwargs: row(site if label.startswith("Here ") else label))
        plan = row("Plan   ·   Three dry bays, six back panels and a solid roof.")
        inspect_house_plan(Mock(), wait, tap, setting, lambda: [plan], capture)
        setting.assert_called_once_with("House plan")
        tap.assert_called_once_with("Back")
        capture.assert_called_once_with("v29-cabin-plan", hero="Lark", site=site)

    def test_plan_is_read_only(self):
        self.plan("Here  ·  -20, 6")
        self.plan("Here  ·  123, -48")

    def test_plan_requires_a_real_site(self):
        for bad in ("Here  ·  ?, ?", "Here  ·  3", "Home  ·  1, 2"):
            with self.subTest(bad=bad), self.assertRaisesRegex(RuntimeError, "site address"):
                self.plan(bad)


class UpgradeGateTests(unittest.TestCase):
    def setUp(self):
        self.old = dict(package=PKG, certificate_sha256=OWNER_CERT, debuggable=False,
                        distribution="release", requested_permissions=[], version_code=3,
                        version_name="0.0.3", sha256=CONVERGENCE, native_abis=["arm64-v8a"],
                        native_library=NATIVE_RELEASE_MEMBER, native_load_alignment_min_bytes=16384)
        self.new = dict(self.old, version_code=4, version_name="0.0.4", sha256=OVERDRIVE)
        self.wayfarer = dict(self.new, version_code=5, version_name="0.0.5", sha256=WAYFARER)

    def test_bower_accepts_the_signed_wingover_download(self):
        old = dict(self.wayfarer, version_name="0.0.93", version_code=93,
                   sha256="64d54e2f02a8f8f5fdcee84372b082016690b62676a5893f4153888ca396a391")
        current = dict(old, version_name="0.0.116", version_code=116, sha256="d"*64)
        self.assertEqual(upgrade_target(old["sha256"], 93), 116)
        for digest, code in ((WINGOVER, 84), (WINGOVER, 116), ("e"*64, 93)):
            with self.subTest(code=code), self.assertRaises(ValueError):
                upgrade_target(digest, code)
        for code in range(94, 116):
            with self.subTest(internal=code), self.assertRaises(ValueError):
                upgrade_target("a"*64, code)
            with self.subTest(previous=code), self.assertRaises(ValueError):
                compare(dict(old, version_name=f"0.0.{code}", version_code=code), current)
        result = compare(old, current)
        self.assertTrue(result["package_upgrade_identity_valid"])
        self.assertFalse(result["installation_verified_by_this_check"])
        self.assertFalse(result["save_preservation_verified_by_this_check"])
        for change in (dict(version_code=93), dict(version_name="0.0.116-qa"),
                       dict(version_name="0.0.0116"), dict(sha256="invalid"),
                       *(dict(version_name=f"0.0.{i}", version_code=i) for i in range(93, 116)),
                       *(dict(sha256=h) for h in (WAYSIDE, WINGOVER, VELVETDEEP, HEELSTRIKE, LACEWING, WHALEFALL,
                                                  ARCFALL, BRINEGLASS, KILNWING, SWOOP, NIGHTJAR, RELIQUARY,
                                                  VELLUM, CROSSROADS, BEDROCK, CONVERGENCE)),
                       dict(native_abis=["x86_64"]), dict(native_library="lib/arm64-v8a/other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"]),
                       dict(debuggable=True), dict(distribution="debug"), dict(certificate_sha256="e"*64),
                       dict(package=PKG+".qa")):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(sha256="c"*64), dict(version_code=84), dict(version_name="0.0.93-qa"),
                       dict(certificate_sha256="b"*64), dict(package=PKG+".qa"), dict(debuggable=True),
                       dict(sha256=VELVETDEEP, version_name="0.0.84", version_code=84)):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)

    def test_bower_accepts_the_signed_wayside_download(self):
        old = dict(self.wayfarer, version_name="0.0.115", version_code=115,
                   sha256="3a217b394cbb46107b8a7ac97dd566a4fb24962078e1c19ed8930746467cc73b")
        current = dict(old, version_name="0.0.116", version_code=116, sha256="d"*64)
        self.assertEqual(WAYSIDE, old["sha256"])
        self.assertEqual(upgrade_target(WAYSIDE, 115), 116)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        for digest, code in ((WINGOVER, 115), (WAYSIDE, 93), (WAYSIDE, 111), (WAYSIDE, 116),
                             ("e"*64, 115), (VELVETDEEP, 115)):
            with self.subTest(digest=digest, code=code), self.assertRaises(ValueError):
                upgrade_target(digest, code)
        for change in (dict(version_name="0.0.115-qa"), dict(version_name="0.0.0115"),
                       dict(version_code=93), dict(version_code=111), dict(version_code=116),
                       dict(sha256=WINGOVER), dict(sha256="a"*64)):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
        for change in (dict(version_code=115), dict(version_name="0.0.116-qa"), dict(version_name="0.0.0116"),
                       *(dict(sha256=h) for h in (WAYSIDE, WINGOVER, VELVETDEEP, CONVERGENCE, "wrong", "A"*64))):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(package=PKG+".qa"), dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(distribution="debug"), dict(native_abis=["x86_64"]), dict(native_library="other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"])):
            with self.subTest(previous=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
            with self.subTest(current=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))

    def test_bower_keeps_the_wayside_profile_without_reselecting(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(115), "The open trail")
        self.assertEqual(journal_button(116), "The open trail")
        for scope in ("Compact", "Unfolded"):
            start, saved = [name+" · "+scope+" layout" for name in ("Standard", "Expanded")]
            wait = Mock(side_effect=[{"text": title} for title in (start, saved, saved, saved)])
            tap, setting, checkpoint = Mock(), Mock(), Mock()
            profile = hud_style(wait, tap, setting, checkpoint, version=115)
            hud_style(wait, tap, setting, checkpoint, profile, version=116, upgraded=True)
            hud_style(wait, tap, setting, checkpoint, profile, version=116)
            self.assertEqual(setting.call_args_list, [call("HUD style"), call("Expanded"),
                                                       call("HUD style"), call("HUD style")])
            self.assertEqual(checkpoint.call_args_list, [call(stage, profile=saved) for stage in
                                                        ("v115-hud", "v116-hud", "v116-hud-return")])

    def test_sorrel_accepts_only_the_signed_bower_download(self):
        old = dict(self.wayfarer, version_name="0.0.116", version_code=116,
                   sha256='9652127e7fbd0c0ff7b83b0e45a1119c10ebc818bf70cf00c19d8fbe190d5eb4')
        current = dict(old, version_name="0.0.117", version_code=117, sha256="d"*64)
        self.assertEqual(old["sha256"], BOWER)
        self.assertEqual(upgrade_target(BOWER, 116), 117)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        for digest, code in ((WAYSIDE, 116), (WINGOVER, 116), (BOWER, 115), (BOWER, 93),
                             (BOWER, 111), (BOWER, 117), ("e"*64, 116), ("f"*64, 117)):
            with self.subTest(digest=digest, code=code), self.assertRaises(ValueError):
                upgrade_target(digest, code)
        for digest, code in ((WINGOVER, 93), (WAYSIDE, 115)):
            historical = dict(old, sha256=digest, version_code=code, version_name=f"0.0.{code}")
            with self.subTest(baseline=code), self.assertRaises(ValueError):
                compare(historical, current)
        for change in (dict(version_name="0.0.116-qa"), dict(version_name="0.0.0116"),
                       dict(version_code=93), dict(version_code=111), dict(version_code=115),
                       dict(version_code=117), dict(sha256=WAYSIDE), dict(sha256="a"*64)):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
        for change in (dict(version_code=116), dict(version_name="0.0.117-qa"), dict(version_name="0.0.0117"),
                       *(dict(sha256=h) for h in (BOWER, WAYSIDE, WINGOVER, VELVETDEEP, CONVERGENCE, "wrong", "A"*64))):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(package=PKG+".qa"), dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(distribution="debug"), dict(native_abis=["x86_64"]), dict(native_library="other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"])):
            with self.subTest(previous=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
            with self.subTest(current=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))

    def test_sorrel_keeps_the_bower_profile_without_reselecting(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(116), "The open trail")
        self.assertEqual(journal_button(117), "The open trail")
        for scope in ("Compact", "Unfolded"):
            start, saved = [name+" · "+scope+" layout" for name in ("Standard", "Expanded")]
            wait = Mock(side_effect=[{"text": title} for title in (start, saved, saved, saved)])
            tap, setting, checkpoint = Mock(), Mock(), Mock()
            profile = hud_style(wait, tap, setting, checkpoint, version=116)
            hud_style(wait, tap, setting, checkpoint, profile, version=117, upgraded=True)
            hud_style(wait, tap, setting, checkpoint, profile, version=117)
            self.assertEqual(setting.call_args_list, [call("HUD style"), call("Expanded"),
                                                       call("HUD style"), call("HUD style")])
            self.assertEqual(checkpoint.call_args_list, [call(stage, profile=saved) for stage in
                                                        ("v116-hud", "v117-hud", "v117-hud-return")])

    def test_squall_accepts_only_the_signed_sorrel_download(self):
        old = dict(self.wayfarer, version_name="0.0.117", version_code=117,
                   sha256='e0ac410b693bfa51590d90b3f7a2064a276932f00dae164822f47f9d5d13e66a')
        current = dict(old, version_name="0.0.118", version_code=118, sha256="d"*64)
        self.assertEqual(old["sha256"], SORREL)
        self.assertEqual(upgrade_target(SORREL, 117), 118)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        for digest, code in ((BOWER, 117), (WAYSIDE, 117), (WINGOVER, 117), (SORREL, 116),
                             (SORREL, 115), (SORREL, 93), (SORREL, 111), (SORREL, 118),
                             ("e"*64, 117), ("f"*64, 118)):
            with self.subTest(digest=digest, code=code), self.assertRaises(ValueError):
                upgrade_target(digest, code)
        for digest, code in ((WINGOVER, 93), (WAYSIDE, 115), (BOWER, 116)):
            historical = dict(old, sha256=digest, version_code=code, version_name=f"0.0.{code}")
            with self.subTest(baseline=code), self.assertRaises(ValueError):
                compare(historical, current)
        for change in (dict(version_name="0.0.117-qa"), dict(version_name="0.0.0117"),
                       dict(version_code=93), dict(version_code=111), dict(version_code=115),
                       dict(version_code=116), dict(version_code=118), dict(sha256=BOWER),
                       dict(sha256=WAYSIDE), dict(sha256="a"*64)):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
        for change in (dict(version_code=117), dict(version_name="0.0.118-qa"), dict(version_name="0.0.0118"),
                       *(dict(sha256=h) for h in (SORREL, BOWER, WAYSIDE, WINGOVER, VELVETDEEP, CONVERGENCE, "wrong", "A"*64))):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(package=PKG+".qa"), dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(distribution="debug"), dict(native_abis=["x86_64"]), dict(native_library="other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"])):
            with self.subTest(previous=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
            with self.subTest(current=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))

    def test_squall_keeps_the_sorrel_profile_without_reselecting(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(117), "The open trail")
        self.assertEqual(journal_button(118), "The open trail")
        for scope in ("Compact", "Unfolded"):
            start, saved = [name+" · "+scope+" layout" for name in ("Standard", "Expanded")]
            wait = Mock(side_effect=[{"text": title} for title in (start, saved, saved, saved)])
            tap, setting, checkpoint = Mock(), Mock(), Mock()
            profile = hud_style(wait, tap, setting, checkpoint, version=117)
            hud_style(wait, tap, setting, checkpoint, profile, version=118, upgraded=True)
            hud_style(wait, tap, setting, checkpoint, profile, version=118)
            self.assertEqual(setting.call_args_list, [call("HUD style"), call("Expanded"),
                                                       call("HUD style"), call("HUD style")])
            self.assertEqual(checkpoint.call_args_list, [call(stage, profile=saved) for stage in
                                                        ("v117-hud", "v118-hud", "v118-hud-return")])

    def test_hedgerow_accepts_only_the_signed_squall_download(self):
        old = dict(self.wayfarer, version_name="0.0.118", version_code=118,
                   sha256='48ed37e00b5d0d3ba4903efe5391b70e3024f98f4e337cf1d5ffa7668914e5a6')
        current = dict(old, version_name="0.0.119", version_code=119, sha256="d"*64)
        self.assertEqual(old["sha256"], SQUALL)
        self.assertEqual(upgrade_target(SQUALL, 118), 119)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        for digest, code in ((SORREL, 118), (BOWER, 118), (WAYSIDE, 118), (WINGOVER, 118),
                             (SQUALL, 117), (SQUALL, 116), (SQUALL, 115), (SQUALL, 93),
                             (SQUALL, 111), (SQUALL, 119), ("e"*64, 118), ("f"*64, 119)):
            with self.subTest(digest=digest, code=code), self.assertRaises(ValueError):
                upgrade_target(digest, code)
        for digest, code in ((WINGOVER, 93), (WAYSIDE, 115), (BOWER, 116), (SORREL, 117)):
            historical = dict(old, sha256=digest, version_code=code, version_name=f"0.0.{code}")
            with self.subTest(baseline=code), self.assertRaises(ValueError):
                compare(historical, current)
        for change in (dict(version_name="0.0.118-qa"), dict(version_name="0.0.0118"),
                       dict(version_code=93), dict(version_code=111), dict(version_code=115),
                       dict(version_code=116), dict(version_code=117), dict(version_code=119),
                       dict(sha256=SORREL), dict(sha256=BOWER), dict(sha256=WAYSIDE), dict(sha256="a"*64)):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
        for change in (dict(version_code=118), dict(version_name="0.0.119-qa"), dict(version_name="0.0.0119"),
                       *(dict(sha256=h) for h in (SQUALL, SORREL, BOWER, WAYSIDE, WINGOVER, VELVETDEEP, CONVERGENCE, "wrong", "A"*64))):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(package=PKG+".qa"), dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(distribution="debug"), dict(native_abis=["x86_64"]), dict(native_library="other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"])):
            with self.subTest(previous=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
            with self.subTest(current=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))

    def test_hedgerow_keeps_the_squall_profile_without_reselecting(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(118), "The open trail")
        self.assertEqual(journal_button(119), "The open trail")
        for scope in ("Compact", "Unfolded"):
            start, saved = [name+" · "+scope+" layout" for name in ("Standard", "Expanded")]
            wait = Mock(side_effect=[{"text": title} for title in (start, saved, saved, saved)])
            tap, setting, checkpoint = Mock(), Mock(), Mock()
            profile = hud_style(wait, tap, setting, checkpoint, version=118)
            hud_style(wait, tap, setting, checkpoint, profile, version=119, upgraded=True)
            hud_style(wait, tap, setting, checkpoint, profile, version=119)
            self.assertEqual(setting.call_args_list, [call("HUD style"), call("Expanded"),
                                                       call("HUD style"), call("HUD style")])
            self.assertEqual(checkpoint.call_args_list, [call(stage, profile=saved) for stage in
                                                        ("v118-hud", "v119-hud", "v119-hud-return")])

    def test_homeward_accepts_only_the_signed_hedgerow_download(self):
        old = dict(self.wayfarer, version_name="0.0.119", version_code=119,
                   sha256='a1692ac0eae59ae00e4335a7288fe857b229570f9621aa712836edb739e7c2a3')
        current = dict(old, version_name="0.0.120", version_code=120, sha256="d"*64)
        self.assertEqual(old["sha256"], HEDGEROW)
        self.assertEqual(upgrade_target(HEDGEROW, 119), 120)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        for digest, code in ((SQUALL, 119), (SORREL, 119), (BOWER, 119), (WAYSIDE, 119), (WINGOVER, 119),
                             (HEDGEROW, 118), (HEDGEROW, 117), (HEDGEROW, 116), (HEDGEROW, 115), (HEDGEROW, 93),
                             (HEDGEROW, 111), (HEDGEROW, 120), ("e"*64, 119), ("f"*64, 120)):
            with self.subTest(digest=digest, code=code), self.assertRaises(ValueError):
                upgrade_target(digest, code)
        for digest, code in ((WINGOVER, 93), (WAYSIDE, 115), (BOWER, 116), (SORREL, 117), (SQUALL, 118)):
            historical = dict(old, sha256=digest, version_code=code, version_name=f"0.0.{code}")
            with self.subTest(baseline=code), self.assertRaises(ValueError):
                compare(historical, current)
        for change in (dict(version_name="0.0.119-qa"), dict(version_name="0.0.0119"),
                       dict(version_code=93), dict(version_code=111), dict(version_code=115),
                       dict(version_code=116), dict(version_code=117), dict(version_code=118), dict(version_code=120),
                       dict(sha256=SQUALL), dict(sha256=SORREL), dict(sha256=BOWER), dict(sha256=WAYSIDE), dict(sha256="a"*64)):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
        for change in (dict(version_code=119), dict(version_name="0.0.120-qa"), dict(version_name="0.0.0120"),
                       *(dict(sha256=h) for h in (HEDGEROW, SQUALL, SORREL, BOWER, WAYSIDE, WINGOVER, VELVETDEEP, CONVERGENCE, "wrong", "A"*64))):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(package=PKG+".qa"), dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(distribution="debug"), dict(native_abis=["x86_64"]), dict(native_library="other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"])):
            with self.subTest(previous=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
            with self.subTest(current=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))

    def test_homeward_keeps_the_hedgerow_profile_without_reselecting(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(119), "The open trail")
        self.assertEqual(journal_button(120), "The open trail")
        for scope in ("Compact", "Unfolded"):
            start, saved = [name+" · "+scope+" layout" for name in ("Standard", "Expanded")]
            wait = Mock(side_effect=[{"text": title} for title in (start, saved, saved, saved)])
            tap, setting, checkpoint = Mock(), Mock(), Mock()
            profile = hud_style(wait, tap, setting, checkpoint, version=119)
            hud_style(wait, tap, setting, checkpoint, profile, version=120, upgraded=True)
            hud_style(wait, tap, setting, checkpoint, profile, version=120)
            self.assertEqual(setting.call_args_list, [call("HUD style"), call("Expanded"),
                                                       call("HUD style"), call("HUD style")])
            self.assertEqual(checkpoint.call_args_list, [call(stage, profile=saved) for stage in
                                                        ("v119-hud", "v120-hud", "v120-hud-return")])

    def test_windfall_accepts_only_the_signed_homeward_download(self):
        old = dict(self.wayfarer, version_name="0.0.120", version_code=120,
                   sha256="1631d41def4ee5c3115f32c35aa239db57c5e8d587620e378a44f5f032a4bdb3")
        current = dict(old, version_name="0.0.121", version_code=121, sha256="d"*64)
        self.assertEqual(old["sha256"], HOMEWARD)
        self.assertEqual(upgrade_target(HOMEWARD, 120), 121)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        prior = ((WINGOVER, 93), (WAYSIDE, 115), (BOWER, 116), (SORREL, 117),
                 (SQUALL, 118), (HEDGEROW, 119))
        for digest, code in prior:
            for wrong in ((digest, 120), (HOMEWARD, code)):
                with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                    upgrade_target(*wrong)
            historical = dict(old, sha256=digest, version_code=code, version_name=f"0.0.{code}")
            with self.subTest(baseline=code), self.assertRaises(ValueError):
                compare(historical, current)
        for wrong in ((HOMEWARD, 111), (HOMEWARD, 121), ("e"*64, 120), ("f"*64, 121)):
            with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                upgrade_target(*wrong)
        for change in (dict(version_name="0.0.120-qa"), dict(version_name="0.0.0120"),
                       *(dict(version_code=v) for v in (93,111,115,116,117,118,119,121)),
                       *(dict(sha256=h) for h in (HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,"a"*64))):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
        for change in (dict(version_code=118), dict(version_code=119), dict(version_code=120),
                       dict(version_name="0.0.121-qa"), dict(version_name="0.0.0121"),
                       *(dict(sha256=h) for h in (HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,
                                                  VELVETDEEP,CONVERGENCE,"wrong","A"*64))):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(package=PKG+".qa"), dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(distribution="debug"), dict(native_abis=["x86_64"]), dict(native_library="other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"])):
            with self.subTest(previous=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
            with self.subTest(current=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))

    def test_windfall_keeps_the_homeward_profile_without_reselecting(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(120), "The open trail")
        self.assertEqual(journal_button(121), "The open trail")
        for scope in ("Compact", "Unfolded"):
            start, saved = [name+" · "+scope+" layout" for name in ("Standard", "Expanded")]
            wait = Mock(side_effect=[{"text": title} for title in (start, saved, saved, saved)])
            tap, setting, checkpoint = Mock(), Mock(), Mock()
            profile = hud_style(wait, tap, setting, checkpoint, version=120)
            hud_style(wait, tap, setting, checkpoint, profile, version=121, upgraded=True)
            hud_style(wait, tap, setting, checkpoint, profile, version=121)
            self.assertEqual(setting.call_args_list, [call("HUD style"), call("Expanded"),
                                                       call("HUD style"), call("HUD style")])
            self.assertEqual(checkpoint.call_args_list, [call(stage, profile=saved) for stage in
                                                        ("v120-hud", "v121-hud", "v121-hud-return")])

    def test_diptych_accepts_only_the_signed_windfall_download(self):
        old = dict(self.wayfarer, version_name="0.0.121", version_code=121,
                   sha256="dd2c70bfc3a4c7a73958314f7b092915e997de4a9d5ad7cf02f29eba02109dc1")
        current = dict(old, version_name="0.0.122", version_code=122, sha256="d"*64)
        self.assertEqual(old["sha256"], WINDFALL)
        self.assertEqual(upgrade_target(WINDFALL, 121), 122)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        prior = ((WINGOVER, 93), (WAYSIDE, 115), (BOWER, 116), (SORREL, 117),
                 (SQUALL, 118), (HEDGEROW, 119), (HOMEWARD, 120))
        for digest, code in prior:
            for wrong in ((digest, 121), (WINDFALL, code)):
                with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                    upgrade_target(*wrong)
            historical = dict(old, sha256=digest, version_code=code, version_name=f"0.0.{code}")
            with self.subTest(baseline=code), self.assertRaises(ValueError):
                compare(historical, current)
        for wrong in ((WINDFALL, 111), (WINDFALL, 122), ("e"*64, 121), ("f"*64, 122)):
            with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                upgrade_target(*wrong)
        for code in (119, 120, 121, 122):
            for digest in (SQUALL, "f"*64):
                with self.subTest(digest=digest, code=code), self.assertRaises(ValueError):
                    upgrade_target(digest, code)
                impostor = dict(old, version_name=f"0.0.{code}", version_code=code, sha256=digest)
                with self.subTest(previous=impostor), self.assertRaises(ValueError):
                    compare(impostor, current)
        for code in (119, 120, 121):
            with self.subTest(skipped=code), self.assertRaises(ValueError):
                compare(old, dict(current, version_name=f"0.0.{code}", version_code=code))
        for change in (dict(version_name="0.0.121-qa"), dict(version_name="0.0.0121"),
                       *(dict(version_code=v) for v in (93,111,115,116,117,118,119,120,122)),
                       *(dict(sha256=h) for h in (HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,"a"*64))):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
        for change in (dict(version_code=118), dict(version_code=119), dict(version_code=120), dict(version_code=121),
                       dict(version_name="0.0.121"), dict(version_name="0.0.122-qa"), dict(version_name="0.0.0122"),
                       *(dict(sha256=h) for h in (WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,
                                                  VELVETDEEP,CONVERGENCE,"wrong","A"*64))):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(package=PKG+".qa"), dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(distribution="debug"), dict(native_abis=["x86_64"]), dict(native_library="other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"])):
            with self.subTest(previous=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
            with self.subTest(current=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))

    def test_diptych_keeps_the_windfall_profile_without_reselecting(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(121), "The open trail")
        self.assertEqual(journal_button(122), "The open trail")
        for scope in ("Compact", "Unfolded"):
            start, saved = [name+" · "+scope+" layout" for name in ("Standard", "Expanded")]
            wait = Mock(side_effect=[{"text": title} for title in (start, saved, saved, saved)])
            tap, setting, checkpoint = Mock(), Mock(), Mock()
            profile = hud_style(wait, tap, setting, checkpoint, version=121)
            hud_style(wait, tap, setting, checkpoint, profile, version=122, upgraded=True)
            hud_style(wait, tap, setting, checkpoint, profile, version=122)
            self.assertEqual(setting.call_args_list, [call("HUD style"), call("Expanded"),
                                                       call("HUD style"), call("HUD style")])
            self.assertEqual(checkpoint.call_args_list, [call(stage, profile=saved) for stage in
                                                        ("v121-hud", "v122-hud", "v122-hud-return")])

    def test_thimblewick_accepts_only_the_signed_diptych_download(self):
        old = dict(self.wayfarer, version_name="0.0.122", version_code=122,
                   sha256="29afc67d5dfe21442f8e91a212a7c8178acc05c7c6fe0bdbcba4aba48996bfbb")
        current = dict(old, version_name="0.0.123", version_code=123, sha256="d"*64)
        self.assertEqual(old["sha256"], DIPTYCH)
        self.assertEqual(upgrade_target(DIPTYCH, 122), 123)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        prior = ((WINGOVER, 93), (WAYSIDE, 115), (BOWER, 116), (SORREL, 117),
                 (SQUALL, 118), (HEDGEROW, 119), (HOMEWARD, 120), (WINDFALL, 121))
        for digest, code in prior:
            for wrong in ((digest, 122), (DIPTYCH, code)):
                with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                    upgrade_target(*wrong)
            historical = dict(old, sha256=digest, version_code=code, version_name=f"0.0.{code}")
            with self.subTest(baseline=code), self.assertRaises(ValueError):
                compare(historical, current)
        for wrong in ((DIPTYCH, 111), (DIPTYCH, 123), ("e"*64, 122), ("f"*64, 123)):
            with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                upgrade_target(*wrong)
        for code in (119, 120, 121, 122, 123):
            for digest in (SQUALL, "f"*64):
                with self.subTest(digest=digest, code=code), self.assertRaises(ValueError):
                    upgrade_target(digest, code)
                impostor = dict(old, version_name=f"0.0.{code}", version_code=code, sha256=digest)
                with self.subTest(previous=impostor), self.assertRaises(ValueError):
                    compare(impostor, current)
        for code in (119, 120, 121, 122):
            with self.subTest(skipped=code), self.assertRaises(ValueError):
                compare(old, dict(current, version_name=f"0.0.{code}", version_code=code))
        for change in (dict(version_name="0.0.122-qa"), dict(version_name="0.0.0122"),
                       *(dict(version_code=v) for v in (93,111,115,116,117,118,119,120,121,123)),
                       *(dict(sha256=h) for h in (WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,"a"*64))):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
        for change in (dict(version_code=118), dict(version_code=119), dict(version_code=120),
                       dict(version_code=121), dict(version_code=122),
                       dict(version_name="0.0.122"), dict(version_name="0.0.123-qa"), dict(version_name="0.0.0123"),
                       *(dict(sha256=h) for h in (DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,
                                                  VELVETDEEP,CONVERGENCE,"wrong","A"*64))):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(package=PKG+".qa"), dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(distribution="debug"), dict(native_abis=["x86_64"]), dict(native_library="other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"])):
            with self.subTest(previous=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
            with self.subTest(current=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))

    def test_thimblewick_keeps_the_diptych_profile_without_reselecting(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(122), "The open trail")
        self.assertEqual(journal_button(123), "The open trail")
        for scope in ("Compact", "Unfolded"):
            start, saved = [name+" · "+scope+" layout" for name in ("Standard", "Expanded")]
            wait = Mock(side_effect=[{"text": title} for title in (start, saved, saved, saved)])
            tap, setting, checkpoint = Mock(), Mock(), Mock()
            profile = hud_style(wait, tap, setting, checkpoint, version=122)
            hud_style(wait, tap, setting, checkpoint, profile, version=123, upgraded=True)
            hud_style(wait, tap, setting, checkpoint, profile, version=123)
            self.assertEqual(setting.call_args_list, [call("HUD style"), call("Expanded"),
                                                       call("HUD style"), call("HUD style")])
            self.assertEqual(checkpoint.call_args_list, [call(stage, profile=saved) for stage in
                                                        ("v122-hud", "v123-hud", "v123-hud-return")])

    def test_gable_accepts_only_the_signed_thimblewick_download(self):
        old = dict(self.wayfarer, version_name="0.0.123", version_code=123,
                   sha256="f8d2a0624d86c70bb00792715a8e6af0086a60029c8479e15b9b83f4d7e77df8")
        current = dict(old, version_name="0.0.124", version_code=124, sha256="d"*64)
        self.assertEqual(old["sha256"], THIMBLEWICK)
        self.assertEqual(upgrade_target(THIMBLEWICK, 123), 124)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        prior = ((WINGOVER, 93), (WAYSIDE, 115), (BOWER, 116), (SORREL, 117),
                 (SQUALL, 118), (HEDGEROW, 119), (HOMEWARD, 120), (WINDFALL, 121), (DIPTYCH, 122))
        for digest, code in prior:
            for wrong in ((digest, 123), (THIMBLEWICK, code)):
                with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                    upgrade_target(*wrong)
            historical = dict(old, sha256=digest, version_code=code, version_name=f"0.0.{code}")
            with self.subTest(baseline=code), self.assertRaises(ValueError):
                compare(historical, current)
        for wrong in ((THIMBLEWICK, 111), (THIMBLEWICK, 124), ("e"*64, 123), ("f"*64, 124)):
            with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                upgrade_target(*wrong)
        for code in (119, 120, 121, 122, 123, 124):
            for digest in (SQUALL, "f"*64):
                with self.subTest(digest=digest, code=code), self.assertRaises(ValueError):
                    upgrade_target(digest, code)
                impostor = dict(old, version_name=f"0.0.{code}", version_code=code, sha256=digest)
                with self.subTest(previous=impostor), self.assertRaises(ValueError):
                    compare(impostor, current)
        for code in (119, 120, 121, 122, 123):
            with self.subTest(skipped=code), self.assertRaises(ValueError):
                compare(old, dict(current, version_name=f"0.0.{code}", version_code=code))
        for change in (dict(version_name="0.0.123-qa"), dict(version_name="0.0.0123"),
                       *(dict(version_code=v) for v in (93,111,115,116,117,118,119,120,121,122,124)),
                       *(dict(sha256=h) for h in (DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,"a"*64))):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
        for change in (dict(version_code=118), dict(version_code=119), dict(version_code=120),
                       dict(version_code=121), dict(version_code=122), dict(version_code=123),
                       dict(version_name="0.0.123"), dict(version_name="0.0.124-qa"), dict(version_name="0.0.0124"),
                       *(dict(sha256=h) for h in (THIMBLEWICK,DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,
                                                  VELVETDEEP,CONVERGENCE,"wrong","A"*64))):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(package=PKG+".qa"), dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(distribution="debug"), dict(native_abis=["x86_64"]), dict(native_library="other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"])):
            with self.subTest(previous=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
            with self.subTest(current=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))

    def test_gable_keeps_the_thimblewick_profile_without_reselecting(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(123), "The open trail")
        self.assertEqual(journal_button(124), "The open trail")
        for scope in ("Compact", "Unfolded"):
            start, saved = [name+" · "+scope+" layout" for name in ("Standard", "Expanded")]
            wait = Mock(side_effect=[{"text": title} for title in (start, saved, saved, saved)])
            tap, setting, checkpoint = Mock(), Mock(), Mock()
            profile = hud_style(wait, tap, setting, checkpoint, version=123)
            hud_style(wait, tap, setting, checkpoint, profile, version=124, upgraded=True)
            hud_style(wait, tap, setting, checkpoint, profile, version=124)
            self.assertEqual(setting.call_args_list, [call("HUD style"), call("Expanded"),
                                                       call("HUD style"), call("HUD style")])
            self.assertEqual(checkpoint.call_args_list, [call(stage, profile=saved) for stage in
                                                        ("v123-hud", "v124-hud", "v124-hud-return")])

    def test_foxglove_accepts_only_the_signed_gable_download(self):
        old = dict(self.wayfarer, version_name="0.0.124", version_code=124,
                   sha256="98b540a33967ab600c4c4b8fe35f0d0d8f502db35a16db0f94be195338298d56")
        current = dict(old, version_name="0.0.125", version_code=125, sha256="d"*64)
        self.assertEqual(old["sha256"], GABLE)
        self.assertEqual(upgrade_target(GABLE, 124), 125)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        prior = ((WINGOVER, 93), (WAYSIDE, 115), (BOWER, 116), (SORREL, 117),
                 (SQUALL, 118), (HEDGEROW, 119), (HOMEWARD, 120), (WINDFALL, 121), (DIPTYCH, 122), (THIMBLEWICK, 123))
        for digest, code in prior:
            for wrong in ((digest, 124), (GABLE, code)):
                with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                    upgrade_target(*wrong)
            historical = dict(old, sha256=digest, version_code=code, version_name=f"0.0.{code}")
            with self.subTest(baseline=code), self.assertRaises(ValueError):
                compare(historical, current)
        for wrong in ((GABLE, 111), (GABLE, 125), ("e"*64, 124), ("f"*64, 125)):
            with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                upgrade_target(*wrong)
        for code in (119, 120, 121, 122, 123, 124, 125):
            for digest in (SQUALL, "f"*64):
                with self.subTest(digest=digest, code=code), self.assertRaises(ValueError):
                    upgrade_target(digest, code)
                impostor = dict(old, version_name=f"0.0.{code}", version_code=code, sha256=digest)
                with self.subTest(previous=impostor), self.assertRaises(ValueError):
                    compare(impostor, current)
        for code in (119, 120, 121, 122, 123, 124):
            with self.subTest(skipped=code), self.assertRaises(ValueError):
                compare(old, dict(current, version_name=f"0.0.{code}", version_code=code))
        for change in (dict(version_name="0.0.124-qa"), dict(version_name="0.0.0124"),
                       *(dict(version_code=v) for v in (93,111,115,116,117,118,119,120,121,122,123,125)),
                       *(dict(sha256=h) for h in (THIMBLEWICK,DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,"a"*64))):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
        for change in (dict(version_code=118), dict(version_code=119), dict(version_code=120),
                       dict(version_code=121), dict(version_code=122), dict(version_code=123), dict(version_code=124),
                       dict(version_name="0.0.124"), dict(version_name="0.0.125-qa"), dict(version_name="0.0.0125"),
                       *(dict(sha256=h) for h in (GABLE,THIMBLEWICK,DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,
                                                  VELVETDEEP,CONVERGENCE,"wrong","A"*64))):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(package=PKG+".qa"), dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(distribution="debug"), dict(native_abis=["x86_64"]), dict(native_library="other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"])):
            with self.subTest(previous=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
            with self.subTest(current=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))

    def test_foxglove_keeps_the_gable_profile_without_reselecting(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(124), "The open trail")
        self.assertEqual(journal_button(125), "The open trail")
        for scope in ("Compact", "Unfolded"):
            start, saved = [name+" · "+scope+" layout" for name in ("Standard", "Expanded")]
            wait = Mock(side_effect=[{"text": title} for title in (start, saved, saved, saved)])
            tap, setting, checkpoint = Mock(), Mock(), Mock()
            profile = hud_style(wait, tap, setting, checkpoint, version=124)
            hud_style(wait, tap, setting, checkpoint, profile, version=125, upgraded=True)
            hud_style(wait, tap, setting, checkpoint, profile, version=125)
            self.assertEqual(setting.call_args_list, [call("HUD style"), call("Expanded"),
                                                       call("HUD style"), call("HUD style")])
            self.assertEqual(checkpoint.call_args_list, [call(stage, profile=saved) for stage in
                                                        ("v124-hud", "v125-hud", "v125-hud-return")])

    def test_buttonwood_accepts_only_the_signed_foxglove_download(self):
        old = dict(self.wayfarer, version_name="0.0.125", version_code=125,
                   sha256="e2719e09c3ff681e02e254e240122edc8be503b8853683f3fcb0cf1ea2ebd179")
        current = dict(old, version_name="0.0.126", version_code=126, sha256="d"*64)
        self.assertEqual(old["sha256"], FOXGLOVE)
        self.assertEqual(upgrade_target(FOXGLOVE, 125), 126)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        prior = ((WINGOVER, 93), (WAYSIDE, 115), (BOWER, 116), (SORREL, 117),
                 (SQUALL, 118), (HEDGEROW, 119), (HOMEWARD, 120), (WINDFALL, 121), (DIPTYCH, 122), (THIMBLEWICK, 123), (GABLE, 124))
        for digest, code in prior:
            for wrong in ((digest, 125), (FOXGLOVE, code)):
                with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                    upgrade_target(*wrong)
            historical = dict(old, sha256=digest, version_code=code, version_name=f"0.0.{code}")
            with self.subTest(baseline=code), self.assertRaises(ValueError):
                compare(historical, current)
        for wrong in ((FOXGLOVE, 111), (FOXGLOVE, 126), ("e"*64, 125), ("f"*64, 126)):
            with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                upgrade_target(*wrong)
        for code in (119, 120, 121, 122, 123, 124, 125, 126):
            for digest in (SQUALL, "f"*64):
                with self.subTest(digest=digest, code=code), self.assertRaises(ValueError):
                    upgrade_target(digest, code)
                impostor = dict(old, version_name=f"0.0.{code}", version_code=code, sha256=digest)
                with self.subTest(previous=impostor), self.assertRaises(ValueError):
                    compare(impostor, current)
        for code in (119, 120, 121, 122, 123, 124, 125):
            with self.subTest(skipped=code), self.assertRaises(ValueError):
                compare(old, dict(current, version_name=f"0.0.{code}", version_code=code))
        for change in (dict(version_name="0.0.125-qa"), dict(version_name="0.0.0125"),
                       *(dict(version_code=v) for v in (93,111,115,116,117,118,119,120,121,122,123,124,126)),
                       *(dict(sha256=h) for h in (GABLE,THIMBLEWICK,DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,"a"*64))):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
        for change in (dict(version_code=118), dict(version_code=119), dict(version_code=120),
                       dict(version_code=121), dict(version_code=122), dict(version_code=123), dict(version_code=124), dict(version_code=125),
                       dict(version_name="0.0.125"), dict(version_name="0.0.126-qa"), dict(version_name="0.0.0126"),
                       *(dict(sha256=h) for h in (FOXGLOVE,GABLE,THIMBLEWICK,DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,
                                                  VELVETDEEP,CONVERGENCE,"wrong","A"*64))):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(package=PKG+".qa"), dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(distribution="debug"), dict(native_abis=["x86_64"]), dict(native_library="other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"])):
            with self.subTest(previous=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
            with self.subTest(current=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))

    def test_buttonwood_keeps_the_foxglove_profile_without_reselecting(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(125), "The open trail")
        self.assertEqual(journal_button(126), "The open trail")
        for scope in ("Compact", "Unfolded"):
            start, saved = [name+" · "+scope+" layout" for name in ("Standard", "Expanded")]
            wait = Mock(side_effect=[{"text": title} for title in (start, saved, saved, saved)])
            tap, setting, checkpoint = Mock(), Mock(), Mock()
            profile = hud_style(wait, tap, setting, checkpoint, version=125)
            hud_style(wait, tap, setting, checkpoint, profile, version=126, upgraded=True)
            hud_style(wait, tap, setting, checkpoint, profile, version=126)
            self.assertEqual(setting.call_args_list, [call("HUD style"), call("Expanded"),
                                                       call("HUD style"), call("HUD style")])
            self.assertEqual(checkpoint.call_args_list, [call(stage, profile=saved) for stage in
                                                        ("v125-hud", "v126-hud", "v126-hud-return")])

    def test_gillsong_accepts_only_the_signed_buttonwood_download(self):
        old = dict(self.wayfarer, version_name="0.0.126", version_code=126,
                   sha256="0d0ffe91feaf540153f5a42ce3af936e1a00231bd9aa3e9e81b8a126afaef240")
        current = dict(old, version_name="0.0.127", version_code=127, sha256="d"*64)
        self.assertEqual(old["sha256"], BUTTONWOOD)
        self.assertEqual(upgrade_target(BUTTONWOOD, 126), 127)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        prior = ((WINGOVER, 93), (WAYSIDE, 115), (BOWER, 116), (SORREL, 117),
                 (SQUALL, 118), (HEDGEROW, 119), (HOMEWARD, 120), (WINDFALL, 121), (DIPTYCH, 122), (THIMBLEWICK, 123), (GABLE, 124), (FOXGLOVE, 125))
        for digest, code in prior:
            for wrong in ((digest, 126), (BUTTONWOOD, code)):
                with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                    upgrade_target(*wrong)
            historical = dict(old, sha256=digest, version_code=code, version_name=f"0.0.{code}")
            with self.subTest(baseline=code), self.assertRaises(ValueError):
                compare(historical, current)
        for wrong in ((BUTTONWOOD, 111), (BUTTONWOOD, 127), ("e"*64, 126), ("f"*64, 127)):
            with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                upgrade_target(*wrong)
        for code in (119, 120, 121, 122, 123, 124, 125, 126, 127):
            for digest in (SQUALL, "f"*64):
                with self.subTest(digest=digest, code=code), self.assertRaises(ValueError):
                    upgrade_target(digest, code)
                impostor = dict(old, version_name=f"0.0.{code}", version_code=code, sha256=digest)
                with self.subTest(previous=impostor), self.assertRaises(ValueError):
                    compare(impostor, current)
        for code in (119, 120, 121, 122, 123, 124, 125, 126):
            with self.subTest(skipped=code), self.assertRaises(ValueError):
                compare(old, dict(current, version_name=f"0.0.{code}", version_code=code))
        for change in (dict(version_name="0.0.126-qa"), dict(version_name="0.0.0126"),
                       *(dict(version_code=v) for v in (93,111,115,116,117,118,119,120,121,122,123,124,125,127)),
                       *(dict(sha256=h) for h in (FOXGLOVE,GABLE,THIMBLEWICK,DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,"a"*64))):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
        for change in (dict(version_code=118), dict(version_code=119), dict(version_code=120),
                       dict(version_code=121), dict(version_code=122), dict(version_code=123), dict(version_code=124), dict(version_code=125), dict(version_code=126),
                       dict(version_name="0.0.126"), dict(version_name="0.0.127-qa"), dict(version_name="0.0.0127"),
                       *(dict(sha256=h) for h in (BUTTONWOOD,FOXGLOVE,GABLE,THIMBLEWICK,DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,
                                                  VELVETDEEP,CONVERGENCE,"wrong","A"*64))):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(package=PKG+".qa"), dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(distribution="debug"), dict(native_abis=["x86_64"]), dict(native_library="other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"])):
            with self.subTest(previous=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
            with self.subTest(current=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))

    def test_gillsong_keeps_the_buttonwood_profile_without_reselecting(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(126), "The open trail")
        self.assertEqual(journal_button(127), "The open trail")
        for scope in ("Compact", "Unfolded"):
            start, saved = [name+" · "+scope+" layout" for name in ("Standard", "Expanded")]
            wait = Mock(side_effect=[{"text": title} for title in (start, saved, saved, saved)])
            tap, setting, checkpoint = Mock(), Mock(), Mock()
            profile = hud_style(wait, tap, setting, checkpoint, version=126)
            hud_style(wait, tap, setting, checkpoint, profile, version=127, upgraded=True)
            hud_style(wait, tap, setting, checkpoint, profile, version=127)
            self.assertEqual(setting.call_args_list, [call("HUD style"), call("Expanded"),
                                                       call("HUD style"), call("HUD style")])
            self.assertEqual(checkpoint.call_args_list, [call(stage, profile=saved) for stage in
                                                        ("v126-hud", "v127-hud", "v127-hud-return")])

    def test_spindrift_accepts_only_the_signed_gillsong_download(self):
        old = dict(self.wayfarer, version_name="0.0.127", version_code=127,
                   sha256="ffa1a38d9a55e0166adc553275d6e071f898b062985d159d8fc8cbe712107447")
        current = dict(old, version_name="0.0.128", version_code=128, sha256="d"*64)
        self.assertEqual(old["sha256"], GILLSONG)
        self.assertEqual(upgrade_target(GILLSONG, 127), 128)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        prior = ((WINGOVER, 93), (WAYSIDE, 115), (BOWER, 116), (SORREL, 117),
                 (SQUALL, 118), (HEDGEROW, 119), (HOMEWARD, 120), (WINDFALL, 121), (DIPTYCH, 122), (THIMBLEWICK, 123), (GABLE, 124), (FOXGLOVE, 125), (BUTTONWOOD, 126))
        for digest, code in prior:
            for wrong in ((digest, 127), (GILLSONG, code)):
                with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                    upgrade_target(*wrong)
            historical = dict(old, sha256=digest, version_code=code, version_name=f"0.0.{code}")
            with self.subTest(baseline=code), self.assertRaises(ValueError):
                compare(historical, current)
        for wrong in ((GILLSONG, 111), (GILLSONG, 128), ("e"*64, 127), ("f"*64, 128)):
            with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                upgrade_target(*wrong)
        for code in (119, 120, 121, 122, 123, 124, 125, 126, 127, 128):
            for digest in (SQUALL, "f"*64):
                with self.subTest(digest=digest, code=code), self.assertRaises(ValueError):
                    upgrade_target(digest, code)
                impostor = dict(old, version_name=f"0.0.{code}", version_code=code, sha256=digest)
                with self.subTest(previous=impostor), self.assertRaises(ValueError):
                    compare(impostor, current)
        for code in (119, 120, 121, 122, 123, 124, 125, 126, 127):
            with self.subTest(skipped=code), self.assertRaises(ValueError):
                compare(old, dict(current, version_name=f"0.0.{code}", version_code=code))
        for change in (dict(version_name="0.0.127-qa"), dict(version_name="0.0.0127"),
                       *(dict(version_code=v) for v in (93,111,115,116,117,118,119,120,121,122,123,124,125,126,128)),
                       *(dict(sha256=h) for h in (BUTTONWOOD,FOXGLOVE,GABLE,THIMBLEWICK,DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,"a"*64))):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
        for change in (dict(version_code=118), dict(version_code=119), dict(version_code=120),
                       dict(version_code=121), dict(version_code=122), dict(version_code=123), dict(version_code=124), dict(version_code=125), dict(version_code=126), dict(version_code=127),
                       dict(version_name="0.0.127"), dict(version_name="0.0.128-qa"), dict(version_name="0.0.0128"),
                       *(dict(sha256=h) for h in (GILLSONG,BUTTONWOOD,FOXGLOVE,GABLE,THIMBLEWICK,DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,
                                                  VELVETDEEP,CONVERGENCE,"wrong","A"*64))):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(package=PKG+".qa"), dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(distribution="debug"), dict(native_abis=["x86_64"]), dict(native_library="other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"])):
            with self.subTest(previous=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
            with self.subTest(current=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))

    def test_spindrift_keeps_the_gillsong_profile_without_reselecting(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(127), "The open trail")
        self.assertEqual(journal_button(128), "The open trail")
        for scope in ("Compact", "Unfolded"):
            start, saved = [name+" · "+scope+" layout" for name in ("Standard", "Expanded")]
            wait = Mock(side_effect=[{"text": title} for title in (start, saved, saved, saved)])
            tap, setting, checkpoint = Mock(), Mock(), Mock()
            profile = hud_style(wait, tap, setting, checkpoint, version=127)
            hud_style(wait, tap, setting, checkpoint, profile, version=128, upgraded=True)
            hud_style(wait, tap, setting, checkpoint, profile, version=128)
            self.assertEqual(setting.call_args_list, [call("HUD style"), call("Expanded"),
                                                       call("HUD style"), call("HUD style")])
            self.assertEqual(checkpoint.call_args_list, [call(stage, profile=saved) for stage in
                                                        ("v127-hud", "v128-hud", "v128-hud-return")])

    def test_silkstep_accepts_only_the_signed_spindrift_download(self):
        old = dict(self.wayfarer, version_name="0.0.128", version_code=128,
                   sha256="5afc649971d8cbd24acad341264a9579af1245d0daa27ff39a986dbb71e44a07")
        current = dict(old, version_name="0.0.129", version_code=129, sha256="d"*64)
        self.assertEqual(old["sha256"], SPINDRIFT)
        self.assertEqual(upgrade_target(SPINDRIFT, 128), 129)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        prior = ((WINGOVER, 93), (WAYSIDE, 115), (BOWER, 116), (SORREL, 117),
                 (SQUALL, 118), (HEDGEROW, 119), (HOMEWARD, 120), (WINDFALL, 121), (DIPTYCH, 122), (THIMBLEWICK, 123), (GABLE, 124), (FOXGLOVE, 125), (BUTTONWOOD, 126), (GILLSONG, 127))
        for digest, code in prior:
            for wrong in ((digest, 128), (SPINDRIFT, code)):
                with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                    upgrade_target(*wrong)
            historical = dict(old, sha256=digest, version_code=code, version_name=f"0.0.{code}")
            with self.subTest(baseline=code), self.assertRaises(ValueError):
                compare(historical, current)
        for wrong in ((SPINDRIFT, 111), (SPINDRIFT, 129), ("e"*64, 128), ("f"*64, 129)):
            with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                upgrade_target(*wrong)
        for code in (119, 120, 121, 122, 123, 124, 125, 126, 127, 128, 129):
            for digest in (SQUALL, "f"*64):
                with self.subTest(digest=digest, code=code), self.assertRaises(ValueError):
                    upgrade_target(digest, code)
                impostor = dict(old, version_name=f"0.0.{code}", version_code=code, sha256=digest)
                with self.subTest(previous=impostor), self.assertRaises(ValueError):
                    compare(impostor, current)
        for code in (119, 120, 121, 122, 123, 124, 125, 126, 127, 128):
            with self.subTest(skipped=code), self.assertRaises(ValueError):
                compare(old, dict(current, version_name=f"0.0.{code}", version_code=code))
        for change in (dict(version_name="0.0.128-qa"), dict(version_name="0.0.0128"),
                       *(dict(version_code=v) for v in (93,111,115,116,117,118,119,120,121,122,123,124,125,126,127,129)),
                       *(dict(sha256=h) for h in (GILLSONG,BUTTONWOOD,FOXGLOVE,GABLE,THIMBLEWICK,DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,"a"*64))):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
        for change in (dict(version_code=118), dict(version_code=119), dict(version_code=120),
                       dict(version_code=121), dict(version_code=122), dict(version_code=123), dict(version_code=124), dict(version_code=125), dict(version_code=126), dict(version_code=127), dict(version_code=128),
                       dict(version_name="0.0.128"), dict(version_name="0.0.129-qa"), dict(version_name="0.0.0129"),
                       *(dict(sha256=h) for h in (SPINDRIFT,GILLSONG,BUTTONWOOD,FOXGLOVE,GABLE,THIMBLEWICK,DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,
                                                  VELVETDEEP,CONVERGENCE,"wrong","A"*64))):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(package=PKG+".qa"), dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(distribution="debug"), dict(native_abis=["x86_64"]), dict(native_library="other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"])):
            with self.subTest(previous=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
            with self.subTest(current=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))

    def test_silkstep_keeps_the_spindrift_profile_without_reselecting(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(128), "The open trail")
        self.assertEqual(journal_button(129), "The open trail")
        for scope in ("Compact", "Unfolded"):
            start, saved = [name+" · "+scope+" layout" for name in ("Standard", "Expanded")]
            wait = Mock(side_effect=[{"text": title} for title in (start, saved, saved, saved)])
            tap, setting, checkpoint = Mock(), Mock(), Mock()
            profile = hud_style(wait, tap, setting, checkpoint, version=128)
            hud_style(wait, tap, setting, checkpoint, profile, version=129, upgraded=True)
            hud_style(wait, tap, setting, checkpoint, profile, version=129)
            self.assertEqual(setting.call_args_list, [call("HUD style"), call("Expanded"),
                                                       call("HUD style"), call("HUD style")])
            self.assertEqual(checkpoint.call_args_list, [call(stage, profile=saved) for stage in
                                                        ("v128-hud", "v129-hud", "v129-hud-return")])

    def test_marquetry_accepts_only_the_signed_silkstep_download(self):
        old = dict(self.wayfarer, version_name="0.0.129", version_code=129,
                   sha256="0e2b2ce1278bfa8d8f2279e3da8405bac3c40484f89238cd9ee14eaaaf00ff59")
        current = dict(old, version_name="0.0.130", version_code=130, sha256="d"*64)
        self.assertEqual(old["sha256"], SILKSTEP)
        self.assertEqual(upgrade_target(SILKSTEP, 129), 130)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        prior = ((WINGOVER, 93), (WAYSIDE, 115), (BOWER, 116), (SORREL, 117),
                 (SQUALL, 118), (HEDGEROW, 119), (HOMEWARD, 120), (WINDFALL, 121), (DIPTYCH, 122), (THIMBLEWICK, 123), (GABLE, 124), (FOXGLOVE, 125), (BUTTONWOOD, 126), (GILLSONG, 127), (SPINDRIFT, 128))
        for digest, code in prior:
            for wrong in ((digest, 129), (SILKSTEP, code)):
                with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                    upgrade_target(*wrong)
            historical = dict(old, sha256=digest, version_code=code, version_name=f"0.0.{code}")
            with self.subTest(baseline=code), self.assertRaises(ValueError):
                compare(historical, current)
        for wrong in ((SILKSTEP, 111), (SILKSTEP, 130), ("e"*64, 129), ("f"*64, 130)):
            with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                upgrade_target(*wrong)
        for code in (119, 120, 121, 122, 123, 124, 125, 126, 127, 128, 129, 130):
            for digest in (SQUALL, "f"*64):
                with self.subTest(digest=digest, code=code), self.assertRaises(ValueError):
                    upgrade_target(digest, code)
                impostor = dict(old, version_name=f"0.0.{code}", version_code=code, sha256=digest)
                with self.subTest(previous=impostor), self.assertRaises(ValueError):
                    compare(impostor, current)
        for code in (119, 120, 121, 122, 123, 124, 125, 126, 127, 128, 129):
            with self.subTest(skipped=code), self.assertRaises(ValueError):
                compare(old, dict(current, version_name=f"0.0.{code}", version_code=code))
        for change in (dict(version_name="0.0.129-qa"), dict(version_name="0.0.0129"),
                       *(dict(version_code=v) for v in (93,111,115,116,117,118,119,120,121,122,123,124,125,126,127,128,130)),
                       *(dict(sha256=h) for h in (SPINDRIFT,GILLSONG,BUTTONWOOD,FOXGLOVE,GABLE,THIMBLEWICK,DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,"a"*64))):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
        for change in (dict(version_code=118), dict(version_code=119), dict(version_code=120),
                       dict(version_code=121), dict(version_code=122), dict(version_code=123), dict(version_code=124), dict(version_code=125), dict(version_code=126), dict(version_code=127), dict(version_code=128), dict(version_code=129),
                       dict(version_name="0.0.129"), dict(version_name="0.0.130-qa"), dict(version_name="0.0.0130"),
                       *(dict(sha256=h) for h in (SILKSTEP,SPINDRIFT,GILLSONG,BUTTONWOOD,FOXGLOVE,GABLE,THIMBLEWICK,DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,
                                                  VELVETDEEP,CONVERGENCE,"wrong","A"*64))):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(package=PKG+".qa"), dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(distribution="debug"), dict(native_abis=["x86_64"]), dict(native_library="other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"])):
            with self.subTest(previous=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
            with self.subTest(current=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))

    def test_marquetry_keeps_the_silkstep_profile_without_reselecting(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(129), "The open trail")
        self.assertEqual(journal_button(130), "The open trail")
        for scope in ("Compact", "Unfolded"):
            start, saved = [name+" · "+scope+" layout" for name in ("Standard", "Expanded")]
            wait = Mock(side_effect=[{"text": title} for title in (start, saved, saved, saved)])
            tap, setting, checkpoint = Mock(), Mock(), Mock()
            profile = hud_style(wait, tap, setting, checkpoint, version=129)
            hud_style(wait, tap, setting, checkpoint, profile, version=130, upgraded=True)
            hud_style(wait, tap, setting, checkpoint, profile, version=130)
            self.assertEqual(setting.call_args_list, [call("HUD style"), call("Expanded"),
                                                       call("HUD style"), call("HUD style")])
            self.assertEqual(checkpoint.call_args_list, [call(stage, profile=saved) for stage in
                                                        ("v129-hud", "v130-hud", "v130-hud-return")])

    def test_shuttle_accepts_only_the_signed_marquetry_download(self):
        old = dict(self.wayfarer, version_name="0.0.130", version_code=130,
                   sha256="c80c57fcb317d4c4b26a83e2554ec500542a63a3eff3f48aa5bca3677f3c4d1e")
        current = dict(old, version_name="0.0.131", version_code=131, sha256="d"*64)
        self.assertEqual(old["sha256"], MARQUETRY)
        self.assertEqual(upgrade_target(MARQUETRY, 130), 131)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        prior = ((WINGOVER, 93), (WAYSIDE, 115), (BOWER, 116), (SORREL, 117),
                 (SQUALL, 118), (HEDGEROW, 119), (HOMEWARD, 120), (WINDFALL, 121), (DIPTYCH, 122), (THIMBLEWICK, 123), (GABLE, 124), (FOXGLOVE, 125), (BUTTONWOOD, 126), (GILLSONG, 127), (SPINDRIFT, 128), (SILKSTEP, 129))
        for digest, code in prior:
            for wrong in ((digest, 130), (MARQUETRY, code)):
                with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                    upgrade_target(*wrong)
            historical = dict(old, sha256=digest, version_code=code, version_name=f"0.0.{code}")
            with self.subTest(baseline=code), self.assertRaises(ValueError):
                compare(historical, current)
        for wrong in ((MARQUETRY, 111), (MARQUETRY, 131), ("e"*64, 130), ("f"*64, 131)):
            with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                upgrade_target(*wrong)
        for code in (119, 120, 121, 122, 123, 124, 125, 126, 127, 128, 129, 130, 131):
            for digest in (SQUALL, "f"*64):
                with self.subTest(digest=digest, code=code), self.assertRaises(ValueError):
                    upgrade_target(digest, code)
                impostor = dict(old, version_name=f"0.0.{code}", version_code=code, sha256=digest)
                with self.subTest(previous=impostor), self.assertRaises(ValueError):
                    compare(impostor, current)
        for code in (119, 120, 121, 122, 123, 124, 125, 126, 127, 128, 129, 130):
            with self.subTest(skipped=code), self.assertRaises(ValueError):
                compare(old, dict(current, version_name=f"0.0.{code}", version_code=code))
        for change in (dict(version_name="0.0.130-qa"), dict(version_name="0.0.0130"),
                       *(dict(version_code=v) for v in (93,111,115,116,117,118,119,120,121,122,123,124,125,126,127,128,129,131)),
                       *(dict(sha256=h) for h in (SILKSTEP,SPINDRIFT,GILLSONG,BUTTONWOOD,FOXGLOVE,GABLE,THIMBLEWICK,DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,"a"*64))):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
        for change in (dict(version_code=118), dict(version_code=119), dict(version_code=120),
                       dict(version_code=121), dict(version_code=122), dict(version_code=123), dict(version_code=124), dict(version_code=125), dict(version_code=126), dict(version_code=127), dict(version_code=128), dict(version_code=129), dict(version_code=130),
                       dict(version_name="0.0.130"), dict(version_name="0.0.131-qa"), dict(version_name="0.0.0131"),
                       *(dict(sha256=h) for h in (MARQUETRY,SILKSTEP,SPINDRIFT,GILLSONG,BUTTONWOOD,FOXGLOVE,GABLE,THIMBLEWICK,DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,
                                                  VELVETDEEP,CONVERGENCE,"wrong","A"*64))):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(package=PKG+".qa"), dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(distribution="debug"), dict(native_abis=["x86_64"]), dict(native_library="other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"])):
            with self.subTest(previous=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
            with self.subTest(current=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))

    def test_shuttle_keeps_the_marquetry_profile_without_reselecting(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(130), "The open trail")
        self.assertEqual(journal_button(131), "The open trail")
        for scope in ("Compact", "Unfolded"):
            start, saved = [name+" · "+scope+" layout" for name in ("Standard", "Expanded")]
            wait = Mock(side_effect=[{"text": title} for title in (start, saved, saved, saved)])
            tap, setting, checkpoint = Mock(), Mock(), Mock()
            profile = hud_style(wait, tap, setting, checkpoint, version=130)
            hud_style(wait, tap, setting, checkpoint, profile, version=131, upgraded=True)
            hud_style(wait, tap, setting, checkpoint, profile, version=131)
            self.assertEqual(setting.call_args_list, [call("HUD style"), call("Expanded"),
                                                       call("HUD style"), call("HUD style")])
            self.assertEqual(checkpoint.call_args_list, [call(stage, profile=saved) for stage in
                                                        ("v130-hud", "v131-hud", "v131-hud-return")])

    def test_last_lantern_requires_exact_pastern_and_production_tuple(self):
        old = dict(self.wayfarer, version_name="0.0.132", version_code=132, sha256=PASTERN)
        current = dict(old, version_name="0.1.0", version_code=133, sha256="d" * 64)
        self.assertEqual(upgrade_target(PASTERN, 132), 133)
        self.assertEqual(upgrade_target(SHUTTLE, 131), 132)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        for previous in (dict(old, sha256="e" * 64), dict(old, version_code=131),
                         dict(old, version_name="0.1.0")):
            with self.subTest(previous=previous), self.assertRaises(ValueError):
                compare(previous, current)
        for change in (dict(sha256=PASTERN), dict(sha256=SHUTTLE), dict(sha256="D" * 64),
                       dict(version_code=132), dict(version_name="0.0.133"),
                       dict(version_name="0.1.0-qa"), dict(certificate_sha256="0" * 64)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, {**current, **change})
        self.assertTrue(installed_version("versionCode=133 minSdk=26\nversionName=0.1.0", 133))
        self.assertTrue(installed_version("versionCode=132 minSdk=26\nversionName=0.0.132", 132))
        self.assertFalse(installed_version("versionCode=133 minSdk=26\nversionName=0.0.133", 133))
        self.assertFalse(installed_version("versionCode=133 minSdk=26\nversionName=0.1.0-qa", 133))

    def test_pastern_accepts_only_the_signed_shuttle_download(self):
        old = dict(self.wayfarer, version_name="0.0.131", version_code=131,
                   sha256="313d3ddab8185c1701f9c8b75e32bbab24c149c2d6c8ba0305de96a8a99859a7")
        current = dict(old, version_name="0.0.132", version_code=132, sha256="d"*64)
        self.assertEqual(old["sha256"], SHUTTLE)
        self.assertEqual(upgrade_target(SHUTTLE, 131), 132)
        pair = compare(old, current)
        self.assertTrue(pair["package_upgrade_identity_valid"])
        self.assertFalse(pair["installation_verified_by_this_check"])
        self.assertFalse(pair["save_preservation_verified_by_this_check"])
        prior = ((WINGOVER, 93), (WAYSIDE, 115), (BOWER, 116), (SORREL, 117),
                 (SQUALL, 118), (HEDGEROW, 119), (HOMEWARD, 120), (WINDFALL, 121), (DIPTYCH, 122), (THIMBLEWICK, 123), (GABLE, 124), (FOXGLOVE, 125), (BUTTONWOOD, 126), (GILLSONG, 127), (SPINDRIFT, 128), (SILKSTEP, 129), (MARQUETRY, 130))
        for digest, code in prior:
            for wrong in ((digest, 131), (SHUTTLE, code)):
                with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                    upgrade_target(*wrong)
            historical = dict(old, sha256=digest, version_code=code, version_name=f"0.0.{code}")
            with self.subTest(baseline=code), self.assertRaises(ValueError):
                compare(historical, current)
        for wrong in ((SHUTTLE, 111), (SHUTTLE, 132), ("e"*64, 131), ("f"*64, 132)):
            with self.subTest(mispaired=wrong), self.assertRaises(ValueError):
                upgrade_target(*wrong)
        for code in (119, 120, 121, 122, 123, 124, 125, 126, 127, 128, 129, 130, 131, 132):
            for digest in (SQUALL, "f"*64):
                with self.subTest(digest=digest, code=code), self.assertRaises(ValueError):
                    upgrade_target(digest, code)
                impostor = dict(old, version_name=f"0.0.{code}", version_code=code, sha256=digest)
                with self.subTest(previous=impostor), self.assertRaises(ValueError):
                    compare(impostor, current)
        for code in (119, 120, 121, 122, 123, 124, 125, 126, 127, 128, 129, 130, 131):
            with self.subTest(skipped=code), self.assertRaises(ValueError):
                compare(old, dict(current, version_name=f"0.0.{code}", version_code=code))
        for change in (dict(version_name="0.0.131-qa"), dict(version_name="0.0.0131"),
                       *(dict(version_code=v) for v in (93,111,115,116,117,118,119,120,121,122,123,124,125,126,127,128,129,130,132)),
                       *(dict(sha256=h) for h in (MARQUETRY,SILKSTEP,SPINDRIFT,GILLSONG,BUTTONWOOD,FOXGLOVE,GABLE,THIMBLEWICK,DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,"a"*64))):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
        for change in (dict(version_code=118), dict(version_code=119), dict(version_code=120),
                       dict(version_code=121), dict(version_code=122), dict(version_code=123), dict(version_code=124), dict(version_code=125), dict(version_code=126), dict(version_code=127), dict(version_code=128), dict(version_code=129), dict(version_code=130), dict(version_code=131),
                       dict(version_name="0.0.131"), dict(version_name="0.0.132-qa"), dict(version_name="0.0.0132"),
                       *(dict(sha256=h) for h in (SHUTTLE,MARQUETRY,SILKSTEP,SPINDRIFT,GILLSONG,BUTTONWOOD,FOXGLOVE,GABLE,THIMBLEWICK,DIPTYCH,WINDFALL,HOMEWARD,HEDGEROW,SQUALL,SORREL,BOWER,WAYSIDE,WINGOVER,
                                                  VELVETDEEP,CONVERGENCE,"wrong","A"*64))):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(package=PKG+".qa"), dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(distribution="debug"), dict(native_abis=["x86_64"]), dict(native_library="other.so"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"])):
            with self.subTest(previous=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)
            with self.subTest(current=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))

    def test_pastern_keeps_the_shuttle_profile_without_reselecting(self):
        from nightfall_upgrade import journal_button
        self.assertEqual(journal_button(131), "The open trail")
        self.assertEqual(journal_button(132), "The open trail")
        for scope in ("Compact", "Unfolded"):
            start, saved = [name+" · "+scope+" layout" for name in ("Standard", "Expanded")]
            wait = Mock(side_effect=[{"text": title} for title in (start, saved, saved, saved)])
            tap, setting, checkpoint = Mock(), Mock(), Mock()
            profile = hud_style(wait, tap, setting, checkpoint, version=131)
            hud_style(wait, tap, setting, checkpoint, profile, version=132, upgraded=True)
            hud_style(wait, tap, setting, checkpoint, profile, version=132)
            self.assertEqual(setting.call_args_list, [call("HUD style"), call("Expanded"),
                                                       call("HUD style"), call("HUD style")])
            self.assertEqual(checkpoint.call_args_list, [call(stage, profile=saved) for stage in
                                                        ("v131-hud", "v132-hud", "v132-hud-return")])

    def test_bower_installed_version_fields(self):
        for code in (93, 111, 115, 116, 117, 118, 119, 120, 121, 122, 123, 124, 125, 126, 127, 128, 129, 130, 131, 132):
            package = f"    versionCode={code} minSdk=26 targetSdk=35\r\n    versionName=0.0.{code}\r\n"
            self.assertTrue(installed_version(package, code))
            for bad in (package.replace(" minSdk", "0 minSdk"), package.replace("\r\n", "-qa\r\n"),
                        package.replace("0.0.", "0.0.0"), package + f"versionName=0.0.{code}"):
                self.assertFalse(installed_version(bad, code))

    def test_pastern_workflow_pair(self):
        root = Path(__file__).resolve().parents[1]
        workflows = root / ".github/workflows"
        candidate = (workflows / "android-official-v0132.yml").read_text(encoding="utf8")
        upgrade = (workflows / "android-upgrade-v0132.yml").read_text(encoding="utf8")
        runner = (root / "tools/check_production_continuity.sh").read_text(encoding="utf8")
        self.assertIn("bash tools/sign_official_apk.sh unsigned/Vesperwake-unsigned.apk signed 0.0.132", candidate)
        self.assertIn("name: vesperwake-owner-signed-v0.0.132", candidate)
        self.assertIn('.path==".github/workflows/android-official-v0132.yml"', upgrade)
        self.assertIn("-n vesperwake-owner-signed-v0.0.132", upgrade)
        self.assertIn("environment: release", candidate)
        self.assertIn("needs: unsigned", candidate)
        self.assertIn("github.event_name == 'workflow_dispatch' && github.repository == 'ShamelesAbyss/Vesperwake' && github.ref == 'refs/heads/main'", candidate)
        self.assertIn('test "$GITHUB_SHA" = "$(jq -r .head_sha run.json)"', upgrade)
        self.assertIn("sha256sum --strict -c SHA256SUMS.txt", upgrade)
        self.assertIn(f"--owner-cert {OWNER_CERT}", upgrade)
        self.assertIn("test_production_motion.py", candidate)
        self.assertIn("test_nightfall_upgrade test_production_motion", upgrade)
        self.assertIn("tools/production_motion.py", upgrade)
        old = "Vesperwake-v0.0.131-android.apk"
        new = "signed/Vesperwake-v0.0.132-android.apk"
        self.assertIn(f"{SHUTTLE}  {old}", upgrade)
        self.assertIn("releases/download/v0.0.131/" + old, upgrade)
        self.assertNotIn("Vesperwake-v0.0.93-android.apk", upgrade + runner)
        self.assertNotIn("Vesperwake-v0.0.115-android.apk", upgrade + runner)
        self.assertNotIn("Vesperwake-v0.0.116-android.apk", upgrade + runner)
        self.assertNotIn("Vesperwake-v0.0.117-android.apk", upgrade + runner)
        self.assertIn("timeout -k 5s 15s adb -s emulator-5554 logcat", runner)
        self.assertNotIn("Vesperwake-v0.0.118-android.apk", upgrade + runner)
        self.assertNotIn("Vesperwake-v0.0.119-android.apk", upgrade + runner)
        self.assertNotIn("Vesperwake-v0.0.120-android.apk", upgrade + runner)
        self.assertNotIn("Vesperwake-v0.0.121-android.apk", upgrade + runner)
        self.assertNotIn("Vesperwake-v0.0.122-android.apk", upgrade + runner)
        self.assertNotIn("Vesperwake-v0.0.123-android.apk", upgrade + runner)
        self.assertNotIn("Vesperwake-v0.0.124-android.apk", upgrade + runner)
        self.assertNotIn("Vesperwake-v0.0.125-android.apk", upgrade + runner)
        self.assertNotIn("Vesperwake-v0.0.126-android.apk", upgrade + runner)
        self.assertNotIn("Vesperwake-v0.0.127-android.apk", upgrade + runner)
        self.assertNotIn("Vesperwake-v0.0.128-android.apk", upgrade + runner)
        self.assertNotIn("Vesperwake-v0.0.129-android.apk", upgrade + runner)
        self.assertNotIn("Vesperwake-v0.0.130-android.apk", upgrade + runner)
        self.assertEqual(upgrade.count("releases/download/"), 1)
        self.assertIn("versionCode='132' versionName='0.0.132'", candidate)
        self.assertIn("timeout-minutes: 84", upgrade)
        self.assertIn(f"tools/verify_nightfall_upgrade.py {old} {new}", upgrade)
        self.assertIn("old=" + old, runner)
        self.assertIn(f'args=({new} --previous "$old")', runner)


    def test_wayside_classic_receipts(self):
        script = Path(__file__).with_name("river_journey.sh").read_text(encoding="utf8")
        classic = script.split("if [[ $mode == classic ]]; then", 1)[1].split("  exit 0\nfi", 1)[0]
        lines = classic.split("step thumbs nightThumbs NIGHT_THUMBS_PASS", 1)[1].splitlines()
        self.assertEqual(lines.count("  grep -Fq 'BOWER_JNI_PASS seed=541 boards=2 dx=-2,2 ivy=12,0,12 moss=1,0 copper=70 stale=2 reopen=1' thumbs.log"), 1)
        self.assertEqual(lines.count("  grep -Fq 'MINNOW_JNI_PASS seed=54 bank=46,6 plant=0,1 tick=421 moss=1,0 lumen=0,1 reopen=2' thumbs.log"), 1)
        self.assertEqual(lines.count("  grep -Fq 'VERDIGRIS_JNI_PASS seed=142 moss=37,16 lamp=45,14 iron=46,15 chime=0 offset=-8 yield=1,1 replay=0 cold=4' thumbs.log"), 1)
        self.assertEqual(lines.count("  grep -Fq 'SQUALL_JNI_PASS seed=142 perch=42,-1 rain=1800 boss=4 call=1 withdraw=1 chime=0 stone=1 lumen=1 cold=1' thumbs.log"), 1)
        self.assertEqual(lines.count("  grep -Fq 'HEDGEROW_JNI_PASS seed=13 firs=56,63 foot=59,4 bear=29 ward=12 nick=8 lunge=9 hp=100 cold=2' thumbs.log"), 1)
        self.assertEqual(lines.count("  grep -Fq 'WINDFALL_JNI_PASS seed=-121 roots=205,207 seeds=0,1,0 moss=+2 cold=2' thumbs.log"), 1)
        self.assertEqual(lines.count("  grep -Fq 'WAYSIDE_JNI_PASS seed=541 sites=84,89 lamps=2 remedies=97,98 reserve=2,1 chime=0 trophies=0' thumbs.log"), 1)
        self.assertEqual(lines.count("  grep -Fq 'FREEHOLD_TOUCH_PASS seed=541 x=85 boss=7 stone=6 drawer=1 call=1 withdraw=1 chime=0' thumbs.log"), 1)
        self.assertEqual(lines.count("  grep -Fq 'FREEHOLD_JNI_PASS seed=541 first=7,8 masks=64,128 retreat reopen' thumbs.log"), 1)
        self.assertEqual(lines.count("  grep -Fq 'SALTWIND_JNI_PASS seed=29 bank=-288,6 moss=2,1,0 timber=0 axe=0 copper=0,25,50,10 lamp=1 cold=2' thumbs.log"), 1)

    def test_wingover_uses_only_the_signed_velvetdeep_download(self):
        old = dict(self.wayfarer, version_name="0.0.84", version_code=84,
                   sha256="13fba2cd15a75eab4be1f96ea43e9763b0b95ea1877766ad72dc2c3335fff4af")
        current = dict(old, version_name="0.0.93", version_code=93, sha256="d"*64)
        self.assertEqual(upgrade_target(old["sha256"], 84), 93)
        with self.assertRaises(ValueError):
            upgrade_target(VELVETDEEP, 72)
        result = compare(old, current)
        self.assertTrue(result["package_upgrade_identity_valid"])
        self.assertFalse(result["installation_verified_by_this_check"])
        self.assertFalse(result["save_preservation_verified_by_this_check"])
        for change in (dict(version_code=84), dict(version_name="0.0.93-qa"),
                       *(dict(version_name=f"0.0.{i}", version_code=i) for i in range(85, 93)),
                       *(dict(sha256=h) for h in (VELVETDEEP, HEELSTRIKE, LACEWING, WHALEFALL, ARCFALL,
                                                  BRINEGLASS, KILNWING, SWOOP, NIGHTJAR, RELIQUARY,
                                                  VELLUM, CROSSROADS, BEDROCK, CONVERGENCE)),
                       dict(native_abis=["x86_64"]), dict(debuggable=True), dict(distribution="debug"),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"]),
                       dict(certificate_sha256="e"*64), dict(package=PKG+".qa")):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(sha256="c"*64), dict(version_code=72),
                       dict(version_name="0.0.84-qa"), dict(certificate_sha256="b"*64),
                       dict(sha256=HEELSTRIKE, version_name="0.0.72", version_code=72)):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)

    def test_velvetdeep_uses_only_the_signed_heelstrike_download(self):
        old = dict(self.wayfarer, version_name="0.0.72", version_code=72,
                   sha256="a78d1d815c15200bb78f96af97a579f28341cc603bfa490a2b5eca885a479523")
        current = dict(old, version_name="0.0.84", version_code=84, sha256="d"*64)
        self.assertEqual(upgrade_target(old["sha256"], 72), 84)
        with self.assertRaises(ValueError):
            upgrade_target(HEELSTRIKE, 62)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=72), dict(version_name="0.0.84-qa"),
                       *(dict(version_name=f"0.0.{i}", version_code=i) for i in range(73, 84)),
                       *(dict(sha256=h) for h in (HEELSTRIKE, LACEWING, WHALEFALL, ARCFALL, BRINEGLASS,
                                                  KILNWING, SWOOP, NIGHTJAR, RELIQUARY, VELLUM, CROSSROADS, BEDROCK)),
                       dict(native_abis=["x86_64"]), dict(debuggable=True),
                       dict(native_load_alignment_min_bytes=4096), dict(requested_permissions=["android.permission.INTERNET"]),
                       dict(certificate_sha256="e"*64), dict(package=PKG+".qa")):
            with self.subTest(candidate=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(sha256="c"*64), dict(version_code=62),
                       dict(version_name="0.0.72-qa"), dict(certificate_sha256="b"*64),
                       dict(sha256=LACEWING, version_name="0.0.62", version_code=62)):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)

    def test_heelstrike_uses_only_the_signed_lacewing_download(self):
        old = dict(self.wayfarer, version_name="0.0.62", version_code=62,
                   sha256="693f83c155537f8ed28fa5619b5a75611d61c92042dea716b4b25c85a07f3c08")
        current = dict(old, version_name="0.0.72", version_code=72, sha256="d"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=62), dict(version_name="0.0.72-qa"),
                       *(dict(version_name=f"0.0.{i}", version_code=i) for i in range(63, 72)),
                       dict(sha256=LACEWING), dict(sha256=WHALEFALL), dict(sha256=ARCFALL), dict(sha256=BRINEGLASS), dict(sha256=KILNWING), dict(sha256=SWOOP), dict(sha256=NIGHTJAR), dict(sha256=RELIQUARY), dict(sha256=VELLUM), dict(sha256=CROSSROADS), dict(sha256=BEDROCK),
                       dict(native_abis=["x86_64"]), dict(debuggable=True),
                       dict(certificate_sha256="e"*64), dict(package=PKG+".qa")):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="c"*64), current)

    def test_lacewing_uses_only_the_signed_whalefall_download(self):
        old = dict(self.wayfarer, version_name="0.0.53", version_code=53,
                   sha256="90a3432d71de2180273f860018dddf9d080402c600a917a1c87c3434c03770be")
        current = dict(old, version_name="0.0.62", version_code=62, sha256="d"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=53), dict(version_name="0.0.62-qa"),
                       *(dict(version_name=f"0.0.{i}", version_code=i) for i in range(54, 62)),
                       dict(sha256=WHALEFALL), dict(sha256=ARCFALL), dict(sha256=BRINEGLASS), dict(sha256=KILNWING), dict(sha256=SWOOP), dict(sha256=NIGHTJAR), dict(sha256=RELIQUARY), dict(sha256=VELLUM), dict(sha256=CROSSROADS), dict(sha256=BEDROCK),
                       dict(native_abis=["x86_64"]), dict(debuggable=True),
                       dict(certificate_sha256="e"*64), dict(package=PKG+".qa")):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="c"*64), current)

    def test_whalefall_uses_only_the_signed_arcfall_download(self):
        old = dict(self.wayfarer, version_name="0.0.50", version_code=50,
                   sha256="e0d0a0481270cb898f4eb997bbd7b580c80bf1e5bdc56031216e44f415c87c18")
        current = dict(old, version_name="0.0.53", version_code=53, sha256="d"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=50), dict(version_name="0.0.53-qa"),
                       dict(version_name="0.0.51",version_code=51),
                       dict(version_name="0.0.52",version_code=52),
                       dict(sha256=ARCFALL), dict(sha256=BRINEGLASS), dict(sha256=KILNWING), dict(sha256=SWOOP), dict(sha256=NIGHTJAR), dict(sha256=RELIQUARY), dict(sha256=VELLUM), dict(sha256=CROSSROADS), dict(sha256=BEDROCK),
                       dict(native_abis=["x86_64"]), dict(debuggable=True),
                       dict(certificate_sha256="e"*64), dict(package=PKG+".qa")):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="c"*64), current)

    def test_arcfall_uses_only_the_signed_brineglass_download(self):
        old = dict(self.wayfarer, version_name="0.0.47", version_code=47,
                   sha256="547cdf1a99203fba0be1f4d560c83dfd8bb5b0615b1f05ddcc9996996d70a9b6")
        current = dict(old, version_name="0.0.50", version_code=50, sha256="d"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=47), dict(version_name="0.0.50-qa"),
                       dict(version_name="0.0.48",version_code=48),
                       dict(version_name="0.0.49",version_code=49),
                       dict(sha256=BRINEGLASS), dict(sha256=KILNWING), dict(sha256=SWOOP), dict(sha256=NIGHTJAR), dict(sha256=RELIQUARY), dict(sha256=VELLUM), dict(sha256=CROSSROADS), dict(sha256=BEDROCK),
                       dict(native_abis=["x86_64"]), dict(debuggable=True),
                       dict(certificate_sha256="e"*64), dict(package=PKG+".qa")):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="c"*64), current)

    def test_brineglass_uses_only_the_signed_kilnwing_download(self):
        old = dict(self.wayfarer, version_name="0.0.46", version_code=46,
                   sha256="7dad7f0b113adb3805d84c5b637eb718c99a2440d50208e63a670ab33503409c")
        current = dict(old, version_name="0.0.47", version_code=47, sha256="d"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=46), dict(version_name="0.0.47-qa"),
                       dict(sha256=KILNWING), dict(sha256=SWOOP), dict(sha256=NIGHTJAR), dict(sha256=RELIQUARY), dict(sha256=VELLUM), dict(sha256=CROSSROADS), dict(sha256=BEDROCK),
                       dict(native_abis=["x86_64"]), dict(debuggable=True),
                       dict(certificate_sha256="e"*64), dict(package=PKG+".qa")):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="c"*64), current)

    def test_kilnwing_uses_only_the_signed_swoop_download(self):
        old = dict(self.wayfarer, version_name="0.0.45", version_code=45,
                   sha256="8f88cb89fcf37f40f1c4ca49552fae31889ee9d6ea36767915f0fa0fa8c01660")
        current = dict(old, version_name="0.0.46", version_code=46, sha256="d"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=45), dict(version_name="0.0.46-qa"),
                       dict(sha256=SWOOP), dict(sha256=NIGHTJAR), dict(sha256=RELIQUARY), dict(sha256=VELLUM), dict(sha256=CROSSROADS), dict(sha256=BEDROCK),
                       dict(native_abis=["x86_64"]), dict(debuggable=True),
                       dict(certificate_sha256="e"*64), dict(package=PKG+".qa")):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="c"*64), current)

    def test_swoop_uses_only_the_signed_nightjar_download(self):
        old = dict(self.wayfarer, version_name="0.0.44", version_code=44,
                   sha256="53ece2a404611d71fa6c58cbde6a227221ecc13ee45fa6a159731426bd6f81b8")
        current = dict(old, version_name="0.0.45", version_code=45, sha256="d"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=44), dict(version_name="0.0.45-qa"),
                       dict(sha256=NIGHTJAR), dict(sha256=RELIQUARY), dict(sha256=VELLUM), dict(sha256=CROSSROADS), dict(sha256=BEDROCK),
                       dict(native_abis=["x86_64"]), dict(debuggable=True),
                       dict(certificate_sha256="e"*64), dict(package=PKG+".qa")):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="c"*64), current)

    def test_nightjar_uses_only_the_signed_reliquary_download(self):
        old = dict(self.wayfarer, version_name="0.0.43", version_code=43,
                   sha256="34673ae8b2128f87540aeff7dbe3cff552db5aa8bbc320530445d3a910c9eb3b")
        current = dict(old, version_name="0.0.44", version_code=44, sha256="d"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=43), dict(version_name="0.0.44-qa"),
                       dict(sha256=RELIQUARY), dict(sha256=VELLUM), dict(sha256=CROSSROADS), dict(sha256=BEDROCK),
                       dict(native_abis=["x86_64"]), dict(debuggable=True),
                       dict(certificate_sha256="e"*64), dict(package=PKG+".qa")):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="c"*64), current)

    def test_reliquary_uses_only_the_signed_vellum_download(self):
        old = dict(self.wayfarer, version_name="0.0.42", version_code=42,
                   sha256="7dbc8c033dd9be6820027794607d5f6196019f63247b92af871a04d264cd6e0b")
        current = dict(old, version_name="0.0.43", version_code=43, sha256="d"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=42), dict(version_name="0.0.43-qa"),
                       dict(sha256=VELLUM), dict(sha256=CROSSROADS), dict(sha256=BEDROCK),
                       dict(native_abis=["x86_64"]), dict(debuggable=True),
                       dict(certificate_sha256="e"*64), dict(package=PKG+".qa")):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="c"*64), current)

    def test_vellum_only_from_the_published_crossroads_download(self):
        old = dict(self.wayfarer, version_name="0.0.33", version_code=33,
                   sha256="29966e61cfab51f16b5dcfb821d3da776a05d3dccaed016d154f9c6041b477da")
        current = dict(old, version_name="0.0.42", version_code=42, sha256="c"*64)
        self.assertEqual(upgrade_target(old["sha256"], 33), 42)
        result = compare(old, current)
        self.assertTrue(result["package_upgrade_identity_valid"])
        self.assertFalse(result["installation_verified_by_this_check"])
        self.assertFalse(result["save_preservation_verified_by_this_check"])
        for code in (*range(33, 42), 43):
            with self.subTest(code=code), self.assertRaises(ValueError):
                compare(old, dict(current, version_name=f"0.0.{code}", version_code=code))
        for change in (dict(version_code=34), dict(version_name="0.0.42-qa"),
                       dict(sha256=CROSSROADS), dict(sha256=BEDROCK), dict(sha256=CONVERGENCE),
                       dict(native_abis=["x86_64"]), dict(native_library="lib/arm64-v8a/other.so"),
                       dict(certificate_sha256="e"*64), dict(distribution="qa"), dict(debuggable=True),
                       dict(package=PKG+".qa"), dict(requested_permissions=["android.permission.INTERNET"]),
                       dict(native_load_alignment_min_bytes=4096)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        for change in (dict(sha256="b"*64), dict(version_name="0.0.33-qa"), dict(version_code=41),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(baseline=change), self.assertRaises(ValueError):
                compare(dict(old, **change), current)

    def test_the_skip_is_exclusive_to_crossroads(self):
        self.assertEqual(upgrade_target(BEDROCK, 32), 33)
        with self.assertRaises(ValueError):
            upgrade_target(CROSSROADS, 32)
        for digest, version in ((BEDROCK, 32), (WAYKEEPER, 31), (RAINLINE, 6)):
            old = dict(self.wayfarer, version_name=f"0.0.{version}", version_code=version, sha256=digest)
            with self.subTest(version=version), self.assertRaises(ValueError):
                compare(old, dict(old, version_name="0.0.42", version_code=42, sha256="c"*64))

    def test_crossroads_requires_exact_bedrock(self):
        old = dict(self.wayfarer, version_name="0.0.32", version_code=32, sha256=BEDROCK)
        current = dict(old, version_name="0.0.33", version_code=33, sha256="c"*64)
        result = compare(old, current)
        self.assertTrue(result["package_upgrade_identity_valid"])
        self.assertFalse(result["installation_verified_by_this_check"])
        self.assertFalse(result["save_preservation_verified_by_this_check"])
        for change in (dict(version_code=32), dict(version_name="0.0.33-qa"),
                       dict(sha256=BEDROCK), dict(sha256=WAYKEEPER), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(package=PKG+".qa"), dict(requested_permissions=["android.permission.INTERNET"]),
                       dict(native_load_alignment_min_bytes=4096)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_bedrock_requires_exact_waykeeper(self):
        old = dict(self.wayfarer, version_name="0.0.31", version_code=31, sha256=WAYKEEPER)
        current = dict(old, version_name="0.0.32", version_code=32, sha256="c"*64)
        result = compare(old, current)
        self.assertTrue(result["package_upgrade_identity_valid"])
        self.assertFalse(result["installation_verified_by_this_check"])
        self.assertFalse(result["save_preservation_verified_by_this_check"])
        for change in (dict(version_code=31), dict(version_name="0.0.32-qa"),
                       dict(sha256=WAYKEEPER), dict(sha256=HORIZON), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(package=PKG+".qa"), dict(requested_permissions=["android.permission.INTERNET"]),
                       dict(native_load_alignment_min_bytes=4096)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_waykeeper_requires_exact_horizon(self):
        old = dict(self.wayfarer, version_name="0.0.30", version_code=30, sha256=HORIZON)
        current = dict(old, version_name="0.0.31", version_code=31, sha256="c"*64)
        result = compare(old, current)
        self.assertTrue(result["package_upgrade_identity_valid"])
        self.assertFalse(result["installation_verified_by_this_check"])
        self.assertFalse(result["save_preservation_verified_by_this_check"])
        for change in (dict(version_code=30), dict(version_name="0.0.31-qa"),
                       dict(sha256=HORIZON), dict(sha256=KINROOT), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(package=PKG+".qa"), dict(requested_permissions=["android.permission.INTERNET"]),
                       dict(native_load_alignment_min_bytes=4096)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_horizon_requires_exact_kinroot(self):
        old = dict(self.wayfarer, version_name="0.0.29", version_code=29, sha256=KINROOT)
        current = dict(old, version_name="0.0.30", version_code=30, sha256="c"*64)
        result = compare(old, current)
        self.assertTrue(result["package_upgrade_identity_valid"])
        self.assertFalse(result["installation_verified_by_this_check"])
        self.assertFalse(result["save_preservation_verified_by_this_check"])
        for change in (dict(version_code=29), dict(version_name="0.0.30-qa"),
                       dict(sha256=KINROOT), dict(sha256=HEARTH), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(package=PKG+".qa"), dict(requested_permissions=["android.permission.INTERNET"]),
                       dict(native_load_alignment_min_bytes=4096)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_kinroot_requires_exact_hearth(self):
        old = dict(self.wayfarer, version_name="0.0.28", version_code=28, sha256=HEARTH)
        current = dict(old, version_name="0.0.29", version_code=29, sha256="c"*64)
        result = compare(old, current)
        self.assertTrue(result["package_upgrade_identity_valid"])
        self.assertFalse(result["installation_verified_by_this_check"])
        self.assertFalse(result["save_preservation_verified_by_this_check"])
        for change in (dict(version_code=28), dict(version_name="0.0.29-qa"),
                       dict(sha256=HEARTH), dict(sha256=GLASSWAKE), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(package=PKG+".qa"), dict(requested_permissions=["android.permission.INTERNET"]),
                       dict(native_load_alignment_min_bytes=4096)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_hearth_requires_exact_glasswake(self):
        old = dict(self.wayfarer, version_name="0.0.27", version_code=27, sha256=GLASSWAKE)
        current = dict(old, version_name="0.0.28", version_code=28, sha256="c"*64)
        result = compare(old, current)
        self.assertTrue(result["package_upgrade_identity_valid"])
        self.assertFalse(result["installation_verified_by_this_check"])
        self.assertFalse(result["save_preservation_verified_by_this_check"])
        for change in (dict(version_code=27), dict(version_name="0.0.28-qa"),
                       dict(sha256=GLASSWAKE), dict(sha256=TWINROOT), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True),
                       dict(package=PKG+".qa"), dict(requested_permissions=["android.permission.INTERNET"]),
                       dict(native_load_alignment_min_bytes=4096)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_glasswake_requires_exact_twinroot(self):
        old = dict(self.wayfarer, version_name="0.0.26", version_code=26, sha256=TWINROOT)
        current = dict(old, version_name="0.0.27", version_code=27, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=26), dict(version_name="0.0.27-qa"),
                       dict(sha256=TWINROOT), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_twinroot_requires_exact_stardrift(self):
        old = dict(self.wayfarer, version_name="0.0.25", version_code=25, sha256=STARDRIFT)
        current = dict(old, version_name="0.0.26", version_code=26, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=25), dict(version_name="0.0.26-qa"),
                       dict(sha256=STARDRIFT), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_stardrift_requires_exact_watersign(self):
        old = dict(self.wayfarer, version_name="0.0.24", version_code=24, sha256=WATERSIGN)
        current = dict(old, version_name="0.0.25", version_code=25, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=24), dict(version_name="0.0.25-qa"),
                       dict(sha256=WATERSIGN), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_watersign_requires_exact_countermark(self):
        old = dict(self.wayfarer, version_name="0.0.23", version_code=23, sha256=COUNTERMARK)
        current = dict(old, version_name="0.0.24", version_code=24, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=23), dict(version_name="0.0.24-qa"),
                       dict(sha256=COUNTERMARK), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_countermark_requires_exact_rainward(self):
        old = dict(self.wayfarer, version_name="0.0.22", version_code=22, sha256=RAINWARD)
        current = dict(old, version_name="0.0.23", version_code=23, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=22), dict(version_name="0.0.23-qa"),
                       dict(sha256=RAINWARD), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_rainward_requires_exact_pathlight(self):
        old = dict(self.wayfarer, version_name="0.0.21", version_code=21, sha256=PATHLIGHT)
        current = dict(old, version_name="0.0.22", version_code=22, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=21), dict(version_name="0.0.22-qa"),
                       dict(sha256=PATHLIGHT), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_pathlight_requires_exact_seedkin(self):
        old = dict(self.wayfarer, version_name="0.0.20", version_code=20, sha256=SEEDKIN)
        current = dict(old, version_name="0.0.21", version_code=21, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=20), dict(version_name="0.0.21-qa"),
                       dict(sha256=SEEDKIN), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_seedkin_requires_exact_drystone(self):
        old = dict(self.wayfarer, version_name="0.0.19", version_code=19, sha256=DRYSTONE)
        current = dict(old, version_name="0.0.20", version_code=20, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=19), dict(version_name="0.0.20-qa"),
                       dict(sha256=DRYSTONE), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_drystone_requires_exact_starweave(self):
        old = dict(self.wayfarer, version_name="0.0.18", version_code=18, sha256=STARWEAVE)
        current = dict(old, version_name="0.0.19", version_code=19, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=18), dict(version_name="0.0.19-qa"),
                       dict(sha256=STARWEAVE), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_starweave_requires_exact_kilnfall(self):
        old = dict(self.wayfarer, version_name="0.0.17", version_code=17, sha256=KILNFALL)
        current = dict(old, version_name="0.0.18", version_code=18, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=17), dict(version_name="0.0.18-qa"),
                       dict(sha256=KILNFALL), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_kilnfall_requires_exact_wayfire(self):
        old = dict(self.wayfarer, version_name="0.0.16", version_code=16, sha256=WAYFIRE)
        current = dict(old, version_name="0.0.17", version_code=17, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=16), dict(version_name="0.0.17-qa"),
                       dict(sha256=WAYFIRE), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_wayfire_requires_exact_counterlight(self):
        old = dict(self.wayfarer, version_name="0.0.15", version_code=15, sha256=COUNTERLIGHT)
        current = dict(old, version_name="0.0.16", version_code=16, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=15), dict(version_name="0.0.16-qa"),
                       dict(sha256=COUNTERLIGHT), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_counterlight_requires_exact_skystep(self):
        old = dict(self.wayfarer, version_name="0.0.14", version_code=14, sha256=SKYSTEP)
        current = dict(old, version_name="0.0.15", version_code=15, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=14), dict(version_name="0.0.15-qa"),
                       dict(sha256=SKYSTEP), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_skystep_requires_exact_moonreach(self):
        old = dict(self.wayfarer, version_name="0.0.13", version_code=13, sha256=MOONREACH)
        current = dict(old, version_name="0.0.14", version_code=14, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=13), dict(version_name="0.0.14-qa"),
                       dict(sha256=MOONREACH), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_moonreach_requires_exact_rainforge(self):
        old = dict(self.wayfarer, version_name="0.0.12", version_code=12, sha256=RAINFORGE)
        current = dict(old, version_name="0.0.13", version_code=13, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=12), dict(version_name="0.0.13-qa"),
                       dict(sha256=RAINFORGE), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_rainforge_requires_exact_aftercurrent(self):
        old = dict(self.wayfarer, version_name="0.0.11", version_code=11, sha256=AFTERCURRENT)
        current = dict(old, version_name="0.0.12", version_code=12, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=11), dict(version_name="0.0.12-qa"),
                       dict(sha256=AFTERCURRENT), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_aftercurrent_requires_exact_spellflight(self):
        old = dict(self.wayfarer, version_name="0.0.10", version_code=10, sha256=SPELLFLIGHT)
        current = dict(old, version_name="0.0.11", version_code=11, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=10), dict(version_name="0.0.11-qa"),
                       dict(sha256=SPELLFLIGHT), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_spellflight_requires_exact_parallax(self):
        old = dict(self.wayfarer, version_name="0.0.9", version_code=9, sha256=PARALLAX)
        current = dict(old, version_name="0.0.10", version_code=10, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=9), dict(version_name="0.0.10-qa"),
                       dict(sha256=PARALLAX), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_parallax_requires_exact_aurelia(self):
        old = dict(self.wayfarer, version_name="0.0.8", version_code=8, sha256=AURELIA)
        current = dict(old, version_name="0.0.9", version_code=9, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=8), dict(version_name="0.0.9-qa"),
                       dict(sha256=AURELIA), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_aurelia_requires_exact_heartstrike(self):
        old = dict(self.wayfarer, version_name="0.0.7", version_code=7, sha256=HEARTSTRIKE)
        current = dict(old, version_name="0.0.8", version_code=8, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=7), dict(version_name="0.0.8-qa"),
                       dict(sha256=HEARTSTRIKE), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_heartstrike_requires_exact_rainline(self):
        old = dict(self.wayfarer, version_name="0.0.6", version_code=6, sha256=RAINLINE)
        current = dict(old, version_name="0.0.7", version_code=7, sha256="c"*64)
        self.assertTrue(compare(old, current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=6), dict(version_name="0.0.7-qa"),
                       dict(sha256=RAINLINE), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(old, dict(current, **change))
        with self.assertRaises(ValueError):
            compare(dict(old, sha256="b"*64), current)

    def test_rainline_requires_exact_wayfarer(self):
        current = dict(self.wayfarer,version_name="0.0.6",version_code=6,sha256="b"*64)
        self.assertTrue(compare(self.wayfarer,current)["package_upgrade_identity_valid"])
        for change in (dict(version_code=5),dict(version_name="0.0.6-qa"),
                       dict(sha256=WAYFARER),dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64),dict(debuggable=True)):
            with self.subTest(change=change),self.assertRaises(ValueError):
                compare(self.wayfarer,dict(current,**change))
        with self.assertRaises(ValueError):
            compare(dict(self.wayfarer,sha256="c"*64),current)
        with self.assertRaises(ValueError):
            compare(self.new,current)

    def test_wayfarer_requires_exact_overdrive_baseline(self):
        report = compare(self.new, self.wayfarer)
        self.assertTrue(report["package_upgrade_identity_valid"])
        self.assertFalse(report["installation_verified_by_this_check"])
        self.assertFalse(report["save_preservation_verified_by_this_check"])
        for change in (dict(version_code=4), dict(version_name="0.0.5-qa"),
                       dict(sha256=OVERDRIVE), dict(native_abis=["x86_64"]),
                       dict(certificate_sha256="e"*64), dict(debuggable=True)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(self.new, dict(self.wayfarer, **change))
        with self.assertRaises(ValueError):
            compare(dict(self.new, sha256="d"*64), self.wayfarer)
        with self.assertRaises(ValueError):
            compare(self.old, self.wayfarer)
        with self.assertRaises(ValueError):
            compare(self.old, dict(self.new, sha256="a"*64))

    def test_static_checks_have_no_runtime_claim(self):
        report = compare(self.old, self.new)
        self.assertTrue(report["package_upgrade_identity_valid"])
        self.assertFalse(report["installation_verified_by_this_check"])
        self.assertFalse(report["save_preservation_verified_by_this_check"])

    def test_baseline_must_be_the_original_download(self):
        with self.assertRaises(ValueError):
            compare(dict(self.old, sha256="a" * 64), self.new)
        with self.assertRaises(ValueError):
            compare(self.new, self.old)

    def test_rejects_tester_and_wrong_identity(self):
        for change in (dict(package=PKG + ".qa.river"), dict(certificate_sha256="a" * 64),
                       dict(version_code=3), dict(version_name="0.0.4-qa"), dict(debuggable=True),
                       dict(native_abis=["x86_64"]), dict(distribution="debug"),
                       dict(requested_permissions=["android.permission.INTERNET"]),
                       dict(native_load_alignment_min_bytes=4096), dict(sha256=CONVERGENCE)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                compare(self.old, dict(self.new, **change))


class InventoryProofTests(unittest.TestCase):
    @patch("nightfall_upgrade.time.sleep")
    def test_mining_must_increase_live_inventory_on_both_baselines(self, _sleep):
        world = {"bounds":"[0,0][1000,1000]"}
        dock = {"bounds":"[0,800][1000,1000]"}
        for source, label in ((CONVERGENCE, "Vesperwake inventory hotbar"), (OVERDRIVE, "Jump"), (WAYFARER, "Jump"), (GLASSWAKE, "Jump"), (CROSSROADS, "Jump"), (VELLUM, "Jump"), (RELIQUARY, "Jump"), (NIGHTJAR, "Jump"), (SWOOP, "Jump"), (WINGOVER, "Jump"), (WAYSIDE, "Jump"), (BOWER, "Jump"), (SORREL, "Jump"), (SQUALL, "Jump"), (HEDGEROW, "Jump"), (HOMEWARD, "Jump"), (WINDFALL, "Jump"), (DIPTYCH, "Jump"), (THIMBLEWICK, "Jump"), (GABLE, "Jump"), (FOXGLOVE, "Jump"), (BUTTONWOOD, "Jump"), (GILLSONG, "Jump"), (SPINDRIFT, "Jump"), (SILKSTEP, "Jump"), (MARQUETRY, "Jump"), (SHUTTLE, "Jump")):
            wait = Mock(side_effect=[world, dock])
            adb = Mock()
            stock = Mock(side_effect=[{"Stone":1},{"Stone":1},{"Stone":2}])
            mine_behind(source, adb, wait, stock)
            wait.assert_called_with(label)
            self.assertEqual(adb.call_count, 2)
            with self.assertRaises(RuntimeError):
                mine_behind(source, adb, Mock(side_effect=[world,dock]), Mock(return_value={"Stone":1}))


class HeroEntryTests(unittest.TestCase):
    def field(self, text, focused="true"):
        return {"class":"android.widget.EditText", "focused":focused, "text":text}

    @patch("smoke_official_apk.time.sleep")
    def test_only_stable_missing_suffix_is_typed(self, _sleep):
        for partial, expected in (("Lar", ["Lark", "k"]), ("Lark", ["Lark"])):
            adb = Mock()
            wait = Mock(side_effect=[self.field(x) for x in
                        (["Hero name", partial] + ([partial] if partial != "Lark" else []) + ["Lark", "Lark"])])
            enter_hero_name(adb, wait, "Lark")
            self.assertEqual([args[3] for args, _ in adb.call_args_list if args[2]=="text"], expected)
            wait.assert_any_call("Lark")

    @patch("smoke_official_apk.time.sleep")
    def test_refuse_wrong_name_or_focus(self, _sleep):
        for entry in [self.field("Lark", "false"), self.field("Mark")]:
            adb = Mock()
            with self.assertRaises(RuntimeError):
                enter_hero_name(adb, Mock(side_effect=[self.field(""),entry,entry]), "Lark")
            adb.assert_called_once_with("shell","input","text","Lark")


class ConfirmationControlTests(unittest.TestCase):
    def test_software_keyboard_must_go_away_before_tapping(self):
        adb = Mock(side_effect=["mImeWindowVis=0x3", "", "mImeWindowVis=0x3", "mImeWindowVis=0x1"])
        with patch("smoke_official_apk.time.sleep"):
            close_keyboard(adb)
        self.assertEqual(adb.call_args_list.count(call("shell","input","keyevent","KEYCODE_BACK")), 1)
        self.assertEqual(adb.call_count, 4)

    def test_hardware_keyboard_never_closes_the_dialog(self):
        for state in ("mInputShown=false", "mImeWindowVis=0x1 mInputShown=true"):
            adb = Mock(return_value=state)
            close_keyboard(adb)
            adb.assert_called_once_with("shell","dumpsys","input_method")

    def test_unknown_keyboard_state_and_stuck_keyboard_block_submission(self):
        with patch("smoke_official_apk.time.sleep"):
            for state in ("", "mInputShown=true"):
                with self.assertRaises(RuntimeError):
                    close_keyboard(Mock(return_value=state))

    def test_active_profile_and_discovery_count(self):
        label="World 2 · Wayfarer · Continental · Nightfall · seed 142 · active"
        for n in range(10):
            row=Mock(return_value={"text":label+f" · {n}/9 discovered"})
            self.assertEqual(verified_discovery_row(row,label),n)
            row.assert_called_once_with(label,prefix=True,enabled=False)
        for kind in ("Unawakened","Nullbloom","Gilded Rot","Convergence"):
            row=Mock(return_value={"text":label+" · 7/9 discovered · "+kind})
            self.assertEqual(verified_discovery_row(row,label,kind),7)
            with self.assertRaises(RuntimeError):
                verified_discovery_row(row,label,"Convergence" if kind!="Convergence" else "Unawakened")
        for text in (label, label+" · 10/9 discovered", label.replace("142","1426")+" · 1/9 discovered"):
            with self.assertRaises(RuntimeError):
                verified_discovery_row(Mock(return_value={"text":text}),label)
