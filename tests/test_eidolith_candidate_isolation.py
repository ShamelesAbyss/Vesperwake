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
        self.assertIn('slotDirectory=SlotDirectory(filesDir.toPath())', field)
        self.assertIn('private val store = AtomicFile(File(context.filesDir, slot.basename))', field)
        restore = field.split("private fun openSaveImport()", 1)[1].split("private fun inspectSaveImport", 1)[0]
        self.assertTrue(restore.index("if(EidolithCandidateProvider.active(packageName))") <
                        restore.index("startActivityForResult"))
        self.assertIn("EidolithCandidateProvider.bind(context,slot)", field)
        self.assertIn("c.isHardwareAccelerated && active && viewportPlaying && hasWindowFocus()", field)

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
