# Genesis developer handoff

**Lantern at the Threshold was not released.** This checkpoint contains
verified local builds and isolated diagnostics. It is not a signed or
Android runtime-qualified version.

## Keep the checkpoints distinct

- `main` remains `07ba8ac29d82adff1b2a9da624eaaa1179876c52`.
- Consolidated development [draft #64](https://github.com/ShamelesAbyss/Vesperwake/pull/64)
  points to `83b91d7d930cf56e49cba8981538704d6c9321b9`, the exact
  source attempted by seven hosted jobs. Those runs stopped before any
  failed job recorded a step; [Android Foundation](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49900398906)
  and [software Vulkan](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49900398773)
  had no job log. There is no established Android assertion failure and
  no successful run to count for this revision.
- The latest app code is `f3c3143eb62115b2b45465f31c92a9319924c6ee`
  on `genesis/staged-verification`. It adds the read-only paired camp
  footprint; published study files after that commit do not affect
  the packaged Android source.
- Separate signing [draft #61](https://github.com/ShamelesAbyss/Vesperwake/pull/61)
  at `e3c70d45f0b61a9bf18515ca911130f3c5a34a7e` includes exact-device
  evidence requirements and release notes. It has not run the signing
  workflow, used owner credentials, or produced a tag. Complete recursive
  trees identify one common added path with the staged game:
  `tools/verify_android_capture_png.py`. The signing form adds the
  byte verifier while preserving the file API and validation logic.

There are seven tracked draft reviews. No branch, old release or
historical emulator artifact was deleted. Apache 2.0 and the original
memorial were preserved. The signing draft now checks the memorial
bytes in both documents before a trusted release build.

## Evidence boundaries

- **Standard developer build, f3c3143.** Two clean paths matched 403
  tracked Android inputs, passed local release lint/assembly, and
  produced byte-identical, unsigned `0.1.0-dev` APKs:
  `fa4e63a1825001db3aecb1af0de77d515cf716892db5569f2aa06b902aef49ee`.
- **Separate developer preview, f3c3143.** `com.shamelessabyss.vesperwake.preview.genesis`,
  `0.2.0-genesis-preview.dev`, Android SDK debug certificate, 3,113,369
  bytes. APK/manifest/signature inspections and private byte readback
  passed, SHA-256
  `89186a04e80a8162b4a06973417edc8a6e4db783ede6f7c96d389d5ef3cdb2b0`.
  No installation of this exact APK took place. It is distinct from
  the older emulator-verified preview and the owner's future APK.
- **Local pre-sign rehearsal, f3c3143 plus reviewed release build file.**
  All 403 inputs were checked first and only the version/build file from
  the signing review was substituted. Exact core tests, release lint and
  assembly passed. SDK inspection found the standard package, code 1,
  name `0.0.1`, min Android API 26, target API 35, and no signature.
  SHA-256 `076e506003a6cae8fca926750ce39fa4bbb3f145f244df4706ee70f467140491`.
  This is a local unmerged rehearsal, not an APK to install or publish.
- **Core and rendering evidence.** Three 524,288-tick routes and all
  192 checkpoints reproduced with identical end hashes and exact
  construction/craft counts. The [Camp benchmark](GENESIS_CAMP_PREVIEW_COST.md)
  checked the new verdict against real terrain and stock. The
  [source geometry study](evidence/genesis/moonstitch-study.svg) and
  [Lumen Loom](GENESIS_LUMEN_LOOM.md) do not depict Android gameplay.

## Safe resumption order

1. Restore runnable CI on a disposable isolated Android runner. Test
   the exact staged APK with its matching instrumentation. Preserve
   installs, gameplay, save/reopen, and current captures, with source
   and APK identities kept together.
2. Once exact-source review passes, integrate the signing proposal on
   an isolated checkpoint and recheck the complete source. Only then
   use the trusted owner signing flow. Confirm the pinned certificate
   on the same release APK that was installed and exercised.
3. Keep the normal release private and only publish after actual
   gameplay evidence, asset checksum and readback checks pass. Do not
   replace the owner's key, reuse older screenshots, or ship a debug APK
   as an official release.
4. Separate phone qualification from emulator or host results.
   Hardware rendering, hinge posture, controller legacy-state transitions,
   audible playback and thermal performance still need direct acceptance
   runs. Continue with real backpack item slots and deeper exploration
   only after the foundation is qualified.

### Exercising the detached device cases when a runner returns

The local disposable runner recognizes the six newer instrumentation
scenarios directly: `campFootprintCanvas`, `controlsVisibilityPreset`,
`surveySealPanel`, `fieldActorsCanvas`, `surveyorStrideCanvas`,
and `mosskipperCanvas`. It treats them as detached fixtures and refuses
compact/wide gameplay attribution. Use a fresh, explicitly disposable
emulator and the exact ordinary debug/app-test pair with its checksum
manifest:

```sh
VESPER_EXPLORATION_DISPOSABLE_EMULATOR=1 bash tools/smoke_exploration.sh \
    campFootprintCanvas VERIFIED_APK_PAIR_DIRECTORY NEW_EVIDENCE_DIRECTORY
```

The tool will not clear existing saves, uninstall packages, or accept a
physical device or an existing Vesperwake package. A fresh disposable
target is required for each invocation. The updated 58-case fake-ADB suite
checks the dispatch and refusals without a real installation. These
scenarios cannot qualify the installed production APK or claim fold,
TalkBack, actual gameplay, or hardware rendering.

### Local, no-ref consolidation rehearsal

For the exact unchanged main tree `fb02b254807d2450b58a4efd266800800ea4d72a`,
game evidence tree `a552e206792499e0f050d4f0c62c9ec1f927e6d0` and
signing tree `22d517d5f4122b18653902c2b6e61a93b7ac3b69`, a local dry
run produced virtual combined tree `9b44b3a1d01b0a6f0ae2b58df6e70e47d8c92481`
with 592 file paths. The sole explicit overlap was the known reviewed PNG
validator extension. The original README and LICENSE bytes matched all
three sources. Each source and result tree identity was independently
recomputed in Python and with Git's object writer in a temporary bare
repository. This did not create a real merged commit, update a ref or
qualify any software.

Fetch the complete, pinned recursive Git tree JSON for each of those
three inputs, name them `main.json`, `game.json`, and `official.json` in a
local directory, then run:

```sh
python3 tools/verify_genesis_merge_plan.py DIRECTORY_WITH_PINNED_TREES
(cd tools && python3 -m unittest -v test_verify_genesis_merge_plan.py)
```

The script rejects unreviewed overlaps and protected file changes.
If the referenced heads change, do not treat this former virtual tree
as permission or evidence to merge a newer result. First read and
test the intended actual integration.

### Paced closeout and distribution checks

The exact final app core also passed a six-minute wall-clock host replay:
21,600 fixed ticks in each lane at a 16.666667 ms target period,
22 byte-identical save/reopen comparisons, and 197 read-only Camp forecast
observations on only one lane. Both lanes matched all movement and gameplay
outcomes: 85 mined, two placed, and one crafted. The final save was
839 bytes (its SHA-256 is in the [raw result](evidence/genesis/closeout/paced-replay.txt)).
The two-lane Kotlin workload measured p95 84.5 microseconds and p99 417.2
microseconds in this environment. Sampled JVM heap peaked at 22,071,384
bytes with a 64 MiB heap limit. It is a single host replay, not a memory
leak proof, Android frame timing, actual rendering, device temperature, or
sustained Pixel performance. Reproduce with `tests/host/PacedReplay.kt`
against the core build and no argument for the full 21,600-tick run.

The actual Android SDK also admitted the correct standard-debug and
side-by-side preview APKs as their own development types, then refused
both as official releases. It refused the unsigned `0.0.1` rehearsal
and refused a standard package presented as side-by-side. The
[raw distribution checks](evidence/genesis/closeout/distribution-boundaries.txt)
are executable via `tools/test_android_distribution_boundaries.py`.
No install, owner key access, new signer, or release was involved.

### Build-variant guard exercised

On the same unmerged release configuration, Gradle's actual task graph
listed release and debug for the standard build. With Genesis preview
selected, it listed debug but no release task. The three combinations of
two optional flags (Genesis preview plus probe, Genesis preview plus WSI,
probe plus WSI) were rejected before a variant could build. This is a
branch-local configuration check, not an NDK, GPU, device or signer run.
