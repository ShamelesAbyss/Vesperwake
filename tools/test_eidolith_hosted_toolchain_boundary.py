# SPDX-License-Identifier: Apache-2.0
import unittest
from pathlib import Path

class Isolated(unittest.TestCase):
    def setUp(self):
        self.gradle = Path("app/build.gradle.kts").read_text()
        self.workflow = Path(".github/workflows/eidolith-candidate-arm64-package-staging.yml").read_text()

    def test_only_candidate_arm64(self):
        self.assertIn('hostedOwnerCandidateToolchain == "ubuntu2404-ndk27.3-cmake3.31.5" &&\n        productionCandidate && candidateAbi == "arm64-v8a"', self.gradle)
        self.assertIn('if (enableWsi || enableVulkanProbe || genesisPreview || prismaPreview || eidolithLab || productionCandidate) it.enable = false', self.gradle)
        self.assertIn('if (productionCandidate) applicationIdSuffix = ".preview.eidolithcandidate"', self.gradle)

    def test_unchanged_before_opt_in(self):
        self.assertIn('if (hostedOwnerCandidateToolchain == null) "27.2.12479018" else "27.3.13750724"', self.gradle)
        self.assertIn('if (hostedOwnerCandidateToolchain == null) "3.22.1" else "3.31.5"', self.gradle)
        self.assertIn('if (hostedOwnerCandidateToolchain != null) buildToolsVersion = "35.0.0"', self.gradle)

    def test_workflow_no_sdk_install_or_secrets(self):
        for absent in ('sdkmanager', 'setup-android', 'secrets.', 'androidTest', 'release:'):
            self.assertNotIn(absent, self.workflow)
        self.assertIn('-Pandroid.builder.sdkDownload=false', self.workflow)
        self.assertIn('-PvesperEidolithHostedOwnerToolchain=ubuntu2404-ndk27.3-cmake3.31.5', self.workflow)
        self.assertLess(self.workflow.index("eidolith_preinstalled_candidate_sdk.py"), self.workflow.index(":app:assembleDebug"))
        self.assertLess(self.workflow.index(":app:assembleDebug"), self.workflow.index("verify_eidolith_candidate_preview.py \\"))
        uploads=self.workflow.split("uses: actions/upload-artifact@")
        self.assertEqual(len(uploads),2)
        self.assertIn("eidolith-arm64-package-only/qualification.json",uploads[1])
        self.assertNotIn(".apk",uploads[1])
        self.assertNotIn("EIDOLITH_ARM64_PACKAGE_ARTIFACT_APPROVED",self.workflow)

if __name__ == "__main__":
    unittest.main()
