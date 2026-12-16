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
