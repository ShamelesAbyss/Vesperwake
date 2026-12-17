# Fieldwork checkpoint: a playable route, not a release

Vesperwake’s private `genesis/blueprint-and-fieldwork` branch adds a connected
Field Pack, Workshop, and first expedition. This note separates host evidence,
Android source checks, and an actual install.

| Scope | Verified evidence | What it does not establish |
|---|---|---|
| Seed 6, **First Light Below** | From natural terrain and an empty pack: move, mine, press Stone, craft Mossbound Pick, earn and install Lumen, then return via 11 collision-checked supports. The installed lamp, supports, and surface position survive exact save reopen. | No universal route, Android dexterity trial, or live encounter claim. |
| Survey | The installed lamp in that route gives a mid-range beacon pulse left and below from the tested surface. Nearby exposed natural Lumen gives none. | A pulse is proximity, not a visible path or line of sight. |
| World creation | A preset only fills editable seed 6. A newly created world requires successful exclusive publication with exact readback. A matching existing seed is not success. | No statement that a failed disk write rolls back automatically; recovered evidence is kept. |
| Field Pack | Real stock, tools, selected material, recipe eligibility and tracked shortages come from game state. Inspection never spends or reserves anything. | Not a slot grid, drag-and-drop, or expanded equipment storage. |
| Workshop | Deterministic batch admission, ingredient limits, and output cap tested, with execution against real earned stock. | No new transaction takes place until Craft is explicitly confirmed. |
| Build targeting | Light and terrain placement use one authoritative admission rule, with four corners for ready and an X for blocked. The actual action rechecks the live world state. | The preview is advisory, not guaranteed to remain valid. |

## Build qualification

- The previous Android baseline at `07ba8ac29d82adff1b2a9da624eaaa1179876c52`
  completed the project’s standard hosted Android workflow
  [49763354405](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49763354405).
  That is not evidence for this development checkpoint.
- The current host suites compile and execute using pinned Kotlin 2.1.21,
  including the 512-seed regression. Android API 35 source and attached
  native smoke scenarios compile independently. Source checks do not
  build a DEX, install an APK, or prove UI assertions on a device.
- The controlled hosted native device diagnostic
  [49780397385](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49780397385)
  shows an unsuccessful job without executed steps. It does not identify
  a product test failure. A separate local Gradle 8.11.1 attempt failed
  resolving Android Gradle Plugin 8.9.3 before packaging.
- **No official APK is qualified from this branch.** Production signing
  remains protected and must be verified on the APK that will actually
  be released, followed by a matching install, gameplay evidence, and
  artifact readback. Developer screenshots are not signing evidence.

Prioritize a working native Android job with real screen and interaction
evidence before promoting the current branch or signing a release.

### Repeat the source-only fallback

With JDK 21, Android SDK platform 35, and the project's pinned Kotlin 2.1.21
dependencies already available offline, set these environment variables
to absolute paths:

- `VESPER_KOTLIN_COMPILER_CP`: compiler-embeddable and its Kotlin/annotations
  dependencies, as a Java classpath.
- `VESPER_KOTLIN_STDLIB`: the exact Kotlin 2.1.21 standard-library jar.
- `VESPER_ANDROID_API35_CP`: API 35 `android.jar`, AndroidX Core 1.13.1,
  Window 1.4.0, Window Java 1.4.0 extracted `classes.jar` entries, and the
  required coroutines jar.

Run `bash tools/check_kotlin_modules.sh NEW_OUTPUT_DIRECTORY`. Use a
non-existing output directory. The script writes separate core, app, and
instrumentation source jars and SHA-256 checksums. Instrumentation uses
the app as its friend module and cannot accidentally use core internals.
Only generated Android R/BuildConfig identifiers are stubbed; Gradle
resource processing, APK packaging, signing, and all native assertions
still require the real Android qualification path.

### Workshop receipts and control ownership

- The Workshop now reports what the live transaction found: insufficient
  carried materials, insufficient room for the whole output batch, an already
  owned pick, an invalid quantity, or exhaustion. The simulation still
  commits the exact requested batch or nothing; stale previews never grant
  supplies, retry a smaller batch, or change the v3 save format.
- The host suite compares 6,000 receipt outcomes and resulting save bytes
  against the prior craft mutators, including one route using mined ingredients.
  The existing independent 8,750-case sequential batch oracle is unchanged.
- Only a fresh keyboard or gamepad button press can claim a key cleared by
  menu, focus, or pane changes. Repeat packets cannot restart movement, aim,
  or use from a cleared state. Analog controller axes keep their existing
  handling. The optional `keyLease` instrumentation scenario checks native
  menu transitions and exact repeat packets at the activity boundary; source
  compilation alone does not qualify this on an emulator or physical foldable.
- The Field Pack describes read-only material inspection even with empty
  stock. The detached large-text Android scenario covers the visible hint
  and the short scrollable body; source compilation is not a device run.

### Local Android packaging evidence (2026-12-16)

A full local build of exact source `b91f7e2d431db79009aa153955dc6a0168364210`
ran with verified Gradle 8.11.1, Temurin JDK 21, Android API 35, and build
tools 35.0.0. `:core:check :app:lintDebug :app:assembleDebug
:app:assembleDebugAndroidTest` succeeded: **92 tasks executed**. Lint reported
0 errors and 33 warnings. The standard app APK was confirmed debuggable;
the development certificate is not the production certificate.

| Development artifact | Bytes | SHA-256 |
|---|---:|---|
| Standard debug APK | 2,920,176 | `db30ee66d928defda4295934697712fae39001f485b32b0a5121ba36dd63d5e8` |
| Instrumentation APK | 164,088 | `46d1a767bb402afc95777414a024ae3779c5ac2ebef04131e1f1676c04408586` |

The APK metadata and signatures were checked, including the development
app check with the project's verifier. The local emulator stopped at disk
preflight before Android booted. These hashes are not evidence of an
installation, physical-device behavior, or an official release.

For a fresh disposable Android emulator and a local debug-artifact
directory containing the matching APK pair and their `SHA256SUMS.txt`,
run the optional key-lease scenario:

```sh
ANDROID_SERIAL=emulator-5554 VESPER_KEY_LEASE_DISPOSABLE_EMULATOR=1 \
  bash tools/smoke_key_lease.sh ARTIFACT_DIR NEW_EVIDENCE_DIR
```

The runner checks the exact emulator identity and QEMU property, both APK
contents, absence of either existing package, and the result marker and
successful instrumentation code. Fifteen host mock cases exercise these
gates; app execution remains a separate requirement.

A separate host regression verifies two adjacent natural Lanternfen columns
at -1 and 0: at tick 1800, only the newly rainy column regrows. A reopened
world reaches byte-for-byte identical state and does not generate inventory.

### Follow-up evidence: control rearming and the Lumen launcher

At exact source `0d315cdda0d1ca59559131899b02253bc2836225`, the local
debug build, instrumentation APK build, and lint passed again (47 tasks
executed, 45 up to date). The debug APK SHA-256 is
`6ce0008ddee39ac16dbd7d597383c395ce9a055789109b38db9aba1c362bbf0b`;
the matching instrumentation APK SHA-256 is
`d635bdab70725edf7012b6ab35076be3cfb6cf396a422dd17d5a9f5da12be149`.
AAPT confirmed the Lumen launcher icon was packed as an adaptive XML resource.
A separate unsigned, non-debug release-variant build of the same source
passed local lint and assemble (65 tasks executed, five up to date);
it was still version `0.1.0-dev` and is not installable or releasable.

The joystick regression verifies neutral rearming in the normalized input
adapter, not physical controller behavior. The natural seed-one camp test
confirms that a wall prevents rest and clearing it restores line of sight,
with no mutation from the queries. It does not establish a safe walking route.
The software emulator needed 7,372.8 MB free to create its userdata partition
and never booted on the test host. Installing, capturing gameplay, and
checking the owner-signed package remain separate gates.

### Reusing the terrain already on screen

The simulation lane keeps its row-major terrain cells across stock-only
changes when the terrain epoch and viewport agree. An earned Wisp launch
spent its Lumen without changing a single tile in the 24×24 host fixture,
so that rebuild can skip 576 tile lookups. Mining the next real tile changed
the raster checksum and forced invalidation; shifting the view still rebuilds.

On a cold lighting calculation, the same stamped raster supplies the central
tiles. Lighting looks up the surrounding halo directly and still checks actual
installed-lamp identity; a glowing tile type is not evidence of a fitted lamp.
The independent comparison matched all 12,708 central cells across three window
sizes in both lighting modes, including a placed lamp and repeated Wisp inputs.
At 78×62, the lighting fill made 2,496 halo tile lookups instead of 7,332 full
tile lookups, eliminating 4,836 repeat lookups. Cache invalidation rejects a
different world, epoch, or window. These are measured host query counts and
exact output comparisons, not frame rate, battery, or hardware claims.
