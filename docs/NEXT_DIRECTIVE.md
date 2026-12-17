# Vesperwake | Next directive workspace

This private branch is isolated from `main` and the release-candidate review. No next-campaign development has started.

## Starting point

- Integrated Genesis candidate: `d01ce90e4067159f4036730004b39da6a406c99d`, [draft #64](https://github.com/ShamelesAbyss/Vesperwake/pull/64).
- Current verified `main` before further qualification: `07ba8ac29d82adff1b2a9da624eaaa1179876c52`.
- [Lantern at the Threshold release-note draft](../release/v0.0.1.md). It is not a GitHub release. The README, Apache-2.0 license and memorial bytes remain unchanged.
- [Genesis handoff](GENESIS_FINAL_HANDOFF.md) records the earlier evidence. This file supersedes its PR-head and open-count snapshot, not its test limitations.

## Latest verified checks

- Exact app/build inputs checked against the combined Git tree. The local offline build passed `:core:check`, `:app:lintRelease`, `:app:assembleRelease`, and `:app:assembleDebugAndroidTest` (117 Gradle tasks, not 117 tests).
- 22 host verifier unit tests passed; the release memorial check passed. APK metadata: standard package, version 0.0.1/code 1, API 26 minimum/API 35 target. Unsigned APK SHA-256: `076e506003a6cae8fca926750ce39fa4bbb3f145f244df4706ee70f467140491`.
- Seven hosted workflows halted with no recorded failed-job steps; [Android Foundation](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49971607223) skipped the emulator jobs. The build log endpoint returned BlobNotFound. Local ADB listed no device; there is no local KVM. This candidate was neither installed nor owner-signed. No tag or release was created.

## Review archive

Only #64 is needed for the integrated candidate. #61 is included in its history; the other closed drafts retain independent research or preview commits. No refs were deleted.

- [#61](https://github.com/ShamelesAbyss/Vesperwake/pull/61) `genesis/official-v0.0.1-qualification` at `e3c70d45f0b61a9bf18515ca911130f3c5a34a7e`
- [#55](https://github.com/ShamelesAbyss/Vesperwake/pull/55) `genesis/cave-pixel-proof` at `8d0bdb076781d214be8ca55440bd4ddbbb3e0634`
- [#43](https://github.com/ShamelesAbyss/Vesperwake/pull/43) `genesis/fold-console-proof` at `8643e235df85c22d81d83e74c7a0e3ab12245464`
- [#35](https://github.com/ShamelesAbyss/Vesperwake/pull/35) `genesis/vulkan-lab` at `c018c0f4674459af7fd3e2f1928dbc09ab32cd30`
- [#32](https://github.com/ShamelesAbyss/Vesperwake/pull/32) `genesis/vulkan-compute-atlas` at `21ec94c37b09fe1920063d3423a9fd977a2c3f82`
- [#28](https://github.com/ShamelesAbyss/Vesperwake/pull/28) `genesis/independent-preview` at `e04a1130b5ddff445a54f5c39a6d583d0b9b9d7b`

## Resume in this order

1. Run the exact candidate and matching tests on a disposable Android runner. Verify launch, movement and save/reopen, and capture actual gameplay. Do not use previous screenshots to qualify the candidate.
2. If the exact draft checks pass, reconcile with current main, then run the trusted owner-signing workflow and verify the pinned certificate on the same installed APK. Complete checksum and GitHub asset readback before publication.
3. Use this workspace for the next directive, not to bypass the release gate. Rebase or reconcile with the finally qualified release when available. Prefer the requested real backpack slots and a clear crafting/inventory loop over further UI-only lists, subject to the actual next directive.
