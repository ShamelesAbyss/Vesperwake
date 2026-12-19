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
        self.assertIn('if (useHostedEidolithToolchain) "27.3.13750724" else "27.2.12479018"', self.gradle)
        self.assertIn('if (useHostedEidolithToolchain) "3.31.5" else "3.22.1"', self.gradle)
        self.assertIn('if (useHostedEidolithToolchain) buildToolsVersion = "35.0.0"', self.gradle)

    def test_companion_qa_is_abi_and_source_scoped(self):
        peer = Path(".github/workflows/eidolith-candidate-x86-package-qa.yml").read_text()
        self.assertIn('hostedOwnerCandidateToolchain == null && productionCandidate && candidateAbi == "x86_64"', self.gradle)
        self.assertIn('vesperEidolithHostedX86QaToolchain=ubuntu2404-ndk27.3-cmake3.31.5', peer)
        self.assertIn('vesperEidolithCandidateAbi=x86_64', peer)
        self.assertIn('d248550e0c346b3f7bf3ecf892647f8cbf66666c',peer)
        self.assertIn('df646530878d43501687293c24a6ef9015216bee',peer)
        self.assertIn(':app:lintDebug :app:assembleDebug',peer)
        self.assertIn('qualification.json',peer)
        for absent in ('sdkmanager', 'setup-android', 'secrets.', 'androidTest', 'release:'):
            self.assertNotIn(absent, peer)
        self.assert_private_ciphertext_only(peer)
        self.assertNotIn('candidate-x86-package-qa', self.workflow)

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
    def assert_private_ciphertext_only(self, workflow):
        uploads=workflow.split("uses: actions/upload-artifact@")
        self.assertEqual(len(uploads),2)
        self.assertIn("openssl cms -encrypt -binary -aes-256-gcm",uploads[0])
        self.assertIn("sha256sum --strict -c",uploads[0])
        self.assertIn("candidate.cms",uploads[1])
        self.assertIn("qualification.json",uploads[1])
        self.assertIn("SHA256SUMS",uploads[1])
        self.assertNotIn(".apk",uploads[1])
        self.assertNotIn("decrypt.key",workflow)
        self.assertEqual(set(line.split("/")[-1] for line in uploads[1].splitlines()
                             if "${{ runner.temp }}" in line),{"candidate.cms","qualification.json","SHA256SUMS"})


if __name__ == "__main__":
    unittest.main()
