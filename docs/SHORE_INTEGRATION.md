# Shore integration checkpoint

This developer branch reconciles the individually exercised Quiet Field (#58), Windglass (#59), Veiled Ore (#60), and first Field Pack/Workshop (#62) on Android baseline `07ba8ac29d82adff1b2a9da624eaaa1179876c52`. It is not the official release branch. No repository visibility, release designation, existing save format, Vulkan default, or owner signing was changed.

The actual combined Kotlin application and Android instrumentation compiled against the Android API 35 platform and AndroidX packages in a local harness. The two generated resource IDs and BuildConfig are represented by local compile-only stubs in that harness, not included in the repo. Native render and input screenshots from individual feature branches are not evidence of this exact combined build. Do not merge or publish the combined build without its own hosted Android runtime tests.

Conflict resolution retained Quiet Field's menu clock and nested modal handling, preserved Windglass rendering/proof, copied the actual ore visibility snapshot, and kept the Field Pack and clipboard native dispatch routes independent. The theme and earned-craft smoke remain separate local work.

The combined host smoke also passed 512 determinism seeds, 1,025 natural-footing seeds, three 65,536-tick replay trails with canonical save hashes, original mobility, camera, audio, Bell and world-slot tests, plus independent Windglass/Veiled Ore/Backpack transaction checks. This measured source checkpoint intentionally does not assert an emulator or physical-device pass on the combined APK.
