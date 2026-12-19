# v0.0.2 save compatibility against the EIDOLITH candidate

## Pins and scope

This test-only contribution is based on EIDOLITH candidate commit `3723e1ea76ca0242a03e2c698b46c8a4e25fcca5` on `engine/eidolith-candidate-x86-package-qa`. Its legacy fixture writer is the exact released v0.0.2 commit `ac78ab186a250c5e454f94292793ff145c5417d3` (tag `v0.0.2`). These immutable revisions are intentionally recorded here and in the PR description; a later candidate update needs a new qualification run.

No real player saves were read or copied. The PR changes no production save format or behavior, renderer, controls, or gameplay. It is separate from Astra's fresh-world input/gameplay smoke in PR #100: this contribution starts with synthetic v0.0.2 binary saves and checks backward compatibility plus recovery from a truncated primary.

## Fixture provenance and independent expectations

`tools/generate-v002-save-fixtures.sh` creates a disposable detached worktree at the pinned release commit, copies in `tools/v002/V002SaveFixtureGenerator.kt`, and runs that source set's Gradle test compiler plus the fixture-generation task. The generator invokes the original release `Sandbox.begin`, simulation/mutation methods, and **the original v0.0.2 `Sandbox.encode()` writer**. It does not call the EIDOLITH candidate's reader or writer. The worktree is removed on exit. The checked-in `.bin` files are synthetic; the adjacent `.properties` manifests are values taken from the original release simulation state before serialization. The test verifies the raw-file SHA-256 against that manifest before handing the bytes to the candidate.

For regeneration, use a preinstalled JDK, cached dependencies, and Gradle 8.11.1 (set `GRADLE_BIN` if it is not on `PATH`). The historical source does not ship a Gradle wrapper. The script accepts only an existing, empty, absolute directory outside the checkout and uses offline mode with SDK auto-download disabled. `out="$(mktemp -d)"; bash tools/generate-v002-save-fixtures.sh "$out"`. It verifies all six binary and manifest pairs.

Every fixture has a unique deterministic seed, non-default player position, elapsed simulation ticks, two mined Moss blocks, six mined Earth blocks, two crafted Stone, a crafted Mossbound Pick, and an Earth tile placed in an open cell. Expected inventory, equipment ownership, player coordinates, seed, edit coordinates, and fixture digest are recorded in the manifest. The reader test checks the generated baseline tile at each mined/placed coordinate, then checks the loaded and reopened candidate state against the release-produced manifest. Candidate `encode()` must also reproduce the original canonical v0.0.2 bytes exactly.

| Descriptor paired with the fixture | Seed | Raw fixture SHA-256 |
| --- | ---: | --- |
| tiny | 61201 | `20975667b4e68f32c5b6787a801091a451e2183d9ff96d627830b503fb0eb20d` |
| small | 61202 | `1700aa8ca13e61d4423d1182e1170c2d86a8c7deaee7595d5f526815f679e609` |
| medium | 61203 | `21bfabf9e1779861be90e2acf6b7555bfd0eac86b9c14c86604c4ed5b864a8c8` |
| large | 61204 | `ac8788c4b7d7c64564023a6cb1c8d08ff1e6b850288114edc326e89c61168895` |
| huge | 61205 | `103875cfe7c6afd0d594691d422b54e1d73f6c3869c344f0be5c19ceb52cad17` |
| titanic | 61206 | `8a5ce929ef18066267f26baf798271a760a317cc3b3a2ef8fcdf57d0f716736a` |

## Current-code checks

The new `:core:checkV002EidolithSaveCompatibility` host task, also attached to `:core:check`, writes each synthetic legacy file under a fresh temporary directory and opens it through production `SlotDirectory.open()` / `WorldSlots.inspect()` / `SaveRecovery` / `Sandbox.decode()`. It compares all expected values, including mined and placed cells, against the producer-side manifest. It encodes with the current writer, makes the normal portable envelope, commits to a different empty slot using production `SlotDirectory.importPortable()` and its staged, no-replace publisher, then constructs a fresh directory instance and reopens the saved file. It checks the canonical bytes and the same expected fields after reopening.

For each of the six bounded `LivingWorldDescriptor.Size` values, the test verifies the saved player and every changed coordinate are within that descriptor's cell bounds. **The legacy v0.0.2 binary format has no world-size field**: it stores a deterministic seed and sparse edits, not one of these six developer descriptor choices. Therefore these six pairings prove the same legacy save is readable and its recorded cells fit each bounded descriptor; they do not prove a persisted size-selection migration or six different v0.0.2 size encodings. There is no such size data in the pinned release save to migrate.

The truncated-primary case writes the last-good original fixture to `.bak` and a one-byte-short copy to the primary path. Production recovery must select the good backup as `READ_ONLY`, return the expected world, and leave both files byte-for-byte unchanged. A fresh `SlotDirectory` reopen repeats those checks, demonstrating that recovery does not replace or erase the last-good file.

## Results and remaining verification

On the pinned candidate source, `:core:checkV002EidolithSaveCompatibility --no-daemon` passed: all six v0.0.2 fixtures decoded, re-encoded, persisted through the production core publisher, and reopened with expected values; all six truncated-primary backup cases reopened read-only without changing either file. The full `:core:check --no-daemon` graph also passed (`BUILD SUCCESSFUL`, 35 tasks). `bash -n tools/generate-v002-save-fixtures.sh` and `git diff --check` passed.

This is host JVM coverage of the real core persistence, recovery, codec, and import/publish code. It does **not** execute the Android `Field.save()` call through `android.util.AtomicFile`, nor verify Activity lifecycle integration, APK installation, or Android storage behavior. `:app:assembleDebug --no-daemon` was attempted but could not compile: the configured Java 21 installation `/usr/lib/jvm/java-21-openjdk-arm64` lacks the `JAVA_COMPILER` capability (`javac`). `ANDROID_HOME` and `ANDROID_SDK_ROOT` were unset and `adb` was not on `PATH`, so no Android build or instrumentation/device run was completed. These remain for Ashlan's candidate qualification. The existing EIDOLITH fresh-world gameplay smoke in #100 remains complementary, not replaced.

No compatibility defect was found in these bounded tests. The result is evidence for the pinned candidate only; it is not an integration, Android, or release claim.

## Convergence verification

The original v0.0.2 core and exact fixture driver were independently compiled with an existing Kotlin 2.4.10 compiler. All six newly generated binary files and manifests matched the committed specimens byte-for-byte. The same host then passed the compatibility tests against exact Convergence `1091a3f` core sources. The alternate compiler invocation establishes the bytes and host reader results, not execution of the portable Gradle wrapper path, Android AtomicFile, or a signed-device upgrade.
