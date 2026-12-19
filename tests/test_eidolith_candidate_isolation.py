# SPDX-License-Identifier: Apache-2.0
"""Source wiring contract. Not APK packaging or Android runtime verification."""
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PACKAGE_PATH = "java/com/shamelessabyss/vesperwake/"
def source(path):
    return (ROOT / path).read_text(encoding="utf-8")

class CandidateIsolation(unittest.TestCase):
    def test_gradle_routes_debug_only_separate_package(self):
        gradle = source("app/build.gradle.kts")
        self.assertIn('gradleProperty("vesperEidolithProductionCandidate").map(String::toBoolean).orElse(false)', gradle)
        self.assertIn('eidolithLab,productionCandidate).count', gradle)
        self.assertIn('withBuildType("release")', gradle)
        self.assertIn('|| eidolithLab || productionCandidate) it.enable = false', gradle)
        self.assertIn('if (productionCandidate) applicationIdSuffix = ".preview.eidolithcandidate"', gradle)
        self.assertIn('manifestPlaceholders["vesperFieldExported"] = !fieldTerrain && !productionCandidate', gradle)
        self.assertIn('if (productionCandidate || strataLab)', gradle)
        self.assertIn('"src/eidolithProductionCandidate/java" else "src/eidolithStock/java"', gradle)
        manifest = source("app/src/main/AndroidManifest.xml")
        self.assertIn('android:allowBackup="false"', manifest)
        self.assertIn('android:name=".AwakeningActivity" android:exported="true"', manifest)
        self.assertIn('android:name=".MainActivity" android:exported="${vesperFieldExported}"', manifest)

    def test_stock_inert_candidate_explicit_and_external_restore_blocked(self):
        stock = source("app/src/eidolithStock/" + PACKAGE_PATH + "EidolithCandidateProvider.kt")
        self.assertNotIn("EidolithFieldNativeEndpoint", stock)
        self.assertIn('fun active(packageName:String)=false', stock)
        self.assertIn('EidolithFieldChunkBinding?=null', stock)
        field = source("app/src/main/" + PACKAGE_PATH + "MainActivity.kt")
        self.assertIn('slotDirectory=SlotDirectory(if(ownerFoldMode) EidolithFoldStore.privateRoot(ownerSaveRoot) else ownerSaveRoot)', field)
        self.assertIn('val ownerSaveRoot=filesDir.toPath()', field)
        self.assertIn('if(ownerFoldMode) WorldSlot.TWO else {', field)
        self.assertIn('private val store = if(ownerSyntheticField==null && !ownerFoldMode) AtomicFile(File(context.filesDir,slot.basename)) else null', field)
        self.assertIn('private var allowSave = ownerSyntheticField==null', field)
        self.assert_save_routes_isolated(field)
        restore = field.split("private fun openSaveImport()", 1)[1].split("private fun inspectSaveImport", 1)[0]
        self.assertTrue(restore.index("if(EidolithCandidateProvider.active(packageName))") <
                        restore.index("startActivityForResult"))
        self.assertIn("EidolithCandidateProvider.bind(context,slot)", field)
        self.assertIn("c.isHardwareAccelerated && active && viewportPlaying && hasWindowFocus()", field)

    def assert_save_routes_isolated(self, field):
        load = field.split("private fun load():Sandbox?", 1)[1].split("private fun save(", 1)[0]
        self.assertLess(load.index("if(ownerFoldMode)"), load.index("return it.claimWorld()"))
        self.assertLess(load.index("return it.claimWorld()"), load.index("requireNotNull(slotDirectory).open(slot)"))
        save = field.split("private fun save(", 1)[1].split("private fun pulse()", 1)[0]
        self.assertIn("if(ownerFoldMode)", save)
        self.assertIn("return verified", save)
        self.assertRegex(save, r"return verified\s*\}\s*val g = world")
        self.assertLess(save.index("ownerFoldStore?.save("), save.index("return verified"))
        self.assertLess(save.index("return verified"), save.index("if (!allowSave) return"))
        self.assertLess(save.index("if (!allowSave) return"), save.index("output.startWrite()"))
        self.assertLess(save.index("val output=store ?: return"), save.index("output.startWrite()"))

    def test_save_isolation_rejects_fallthrough_and_moved_stock_guard(self):
        field = source("app/src/main/" + PACKAGE_PATH + "MainActivity.kt")
        _, save = field.split("private fun save(", 1)
        prefix = field[:-len(save)]
        fallthrough = save.replace("return verified", "verified", 1)
        self.assertNotEqual(save, fallthrough)
        with self.assertRaises(AssertionError):
            self.assert_save_routes_isolated(prefix + fallthrough)
        guard = "if (!allowSave) return false"
        self.assertIn(guard, save)
        late_guard = save.replace(guard, "", 1).replace(
            "val out = output.startWrite()", "val out = output.startWrite()\n            " + guard, 1)
        with self.assertRaises(AssertionError):
            self.assert_save_routes_isolated(prefix + late_guard)

    def test_normal_menu_trial_is_candidate_only_without_backing_store(self):
        stock = source("app/src/eidolithStock/" + PACKAGE_PATH + "EidolithCandidateProvider.kt")
        self.assertIn("EidolithOwnerPreviewEntry?=null", stock)
        on_title = source("app/src/main/" + PACKAGE_PATH + "AwakeningActivity.kt")
        self.assertIn("EidolithCandidateProvider.ownerPreview(this)", on_title)
        self.assertIn("ownerPreview?.stop()", on_title)
        field = source("app/src/main/" + PACKAGE_PATH + "MainActivity.kt")
        transient = field.split("internal fun newTransientOwnerPreviewField", 1)[1].split("private class Field", 1)[0]
        self.assertIn("EidolithCandidateProvider.active(context.packageName) && transient.isLive()", transient)
        self.assertIn("Field(context,slot,null,", transient)
        self.assertIn("ownerSyntheticField=transient", transient)
        provider = source("app/src/eidolithProductionCandidate/" + PACKAGE_PATH + "EidolithCandidateProvider.kt")
        self.assertIn('BuildConfig.DEBUG && packageName==PACKAGE', provider)
        self.assertIn('com.shamelessabyss.vesperwake.preview.eidolithcandidate', provider)

    def assert_candidate_forwarding(self, title):
        create = title.split("override fun onCreate(state: Bundle?)", 1)[1].split(
            "override fun onStart()", 1)[0]
        gate = "if (EidolithCandidateProvider.active(packageName)) {"
        self.assertIn(gate, create)
        candidate, stock_create = create.split(gate, 1)[1].split("        val showIntro", 1)
        flags = ("Intent.FLAG_ACTIVITY_CLEAR_TOP", "Intent.FLAG_ACTIVITY_SINGLE_TOP")
        self.assertIn("if (Build.VERSION.SDK_INT >= 29) {", candidate)
        self.assertRegex(candidate, r"MainActivity::class\.java\)\.addFlags\(\s+"
                         + r"Intent\.FLAG_ACTIVITY_CLEAR_TOP\s+or\s+Intent\.FLAG_ACTIVITY_SINGLE_TOP"
                         + r"\s+\)\)\s+finish\(\)")
        self.assertIn("            return\n        }", candidate)
        self.assertNotIn("startActivity(", stock_create)
        stock_forward = title.split("private fun enterExpedition(slot: WorldSlot?)", 1)[1].split(
            "private fun action", 1)[0]
        self.assertIn("startActivity(Intent(this, MainActivity::class.java))", stock_forward)
        self.assertNotIn(".addFlags(", stock_forward)
        self.assertNotIn(".setFlags(", stock_forward)
        for flag in flags:
            self.assertEqual(title.count(flag), 1)

    def test_candidate_forwarding_reuses_only_the_existing_activity(self):
        title = source("app/src/main/" + PACKAGE_PATH + "AwakeningActivity.kt")
        self.assert_candidate_forwarding(title)
        manifest = source("app/src/main/AndroidManifest.xml")
        self.assertIn('android:launchMode="singleTop"', manifest)

    def test_candidate_forwarding_rejects_missing_flags_or_stock_bleed(self):
        title = source("app/src/main/" + PACKAGE_PATH + "AwakeningActivity.kt")
        gate = "if (EidolithCandidateProvider.active(packageName)) {"
        with self.assertRaises(AssertionError):
            self.assert_candidate_forwarding(title.replace(gate, "if (true) {", 1))
        for flag in ("Intent.FLAG_ACTIVITY_CLEAR_TOP", "Intent.FLAG_ACTIVITY_SINGLE_TOP"):
            with self.subTest(flag=flag), self.assertRaises(AssertionError):
                self.assert_candidate_forwarding(title.replace(flag, "0", 1))
            with self.subTest(stock_flag=flag), self.assertRaises(AssertionError):
                self.assert_candidate_forwarding(title.replace(
                    "startActivity(Intent(this, MainActivity::class.java))",
                    "startActivity(Intent(this, MainActivity::class.java).addFlags(" + flag + "))",
                    1))

    def test_candidate_native_target_does_not_link_lab_or_reuse_hardware_images(self):
        cmake = source("app/src/main/cpp/CMakeLists.txt")
        block = cmake.split('if(VESPER_EIDOLITH_PRODUCTION_CANDIDATE)', 1)[1].split('\nif(VESPER_WSI)', 1)[0]
        self.assertIn('message(FATAL_ERROR', block)
        self.assertIn('add_library(vesper_wsi SHARED eidolith_field_terrain.cpp)', block)
        self.assertIn('VESPER_EIDOLITH_FIELD_EXPORT=1', block)
        self.assertIn('max-page-size=16384', block)
        self.assertNotIn('wsi_preview.cpp', block)
        endpoint = source("app/src/eidolithFieldWorker/" + PACKAGE_PATH + "eidolith/EidolithFieldNativeTerrain.kt")
        self.assertIn('budget.compareAndSet(available,available-1)', endpoint)
        self.assertNotIn('budget.incrementAndGet()', endpoint)
        self.assertNotIn('.recycle()', endpoint)
        self.assertIn('owns JNI.', endpoint)

if __name__ == "__main__":
    unittest.main()
