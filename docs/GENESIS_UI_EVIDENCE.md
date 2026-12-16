# Genesis Android evidence scenarios

These optional scenarios add stricter evidence capture without changing the ordinary smoke paths. They require a freshly booted, disposable Android emulator with the exact matching debug app and instrumentation APKs. Do not run them on a player's install or existing save. A compiled test APK is not a test pass.

After using the existing emulator-target check and installing the matching test pair, run one scenario on the disposable emulator using:

```sh
adb -s "$serial" shell am instrument -w -r -e scenario FIELD -e geometry compact \
  com.shamelessabyss.vesperwake.test/com.shamelessabyss.vesperwake.GenesisSmoke
```

Replace `FIELD` with one of these names. Use fresh app data for each scenario; do not re-use an evidence file. Save the full instrumentation stream and require both the scenario-specific marker and `INSTRUMENTATION_CODE: -1`.

| Scenario | Required marker | Evidence and scope |
| --- | --- | --- |
| `fieldPackEvidence` | `FIELD_PACK_EVIDENCE_SMOKE_PASS` | `genesis-empty-workshop-qualified.png` and `genesis-field-pack-qualified.png`. The active app window must retain its visible modal labels, paused tick and modal revision across capture, including after the pack touch is released. |
| `earnedBatchEvidence` | `EARNED_BATCH_EVIDENCE_SMOKE_PASS` | `genesis-batch-before-use-qualified.png` with the exact two-item quote before activation. The same scenario confirms the real tap, shows the exact spent and made amounts when Workshop is reopened, then verifies live and saved inventory values. |
| `weatherMotionPreference` | `WEATHER_MOTION_PREFERENCE_SMOKE_PASS` | Fresh DEBUG emulator: default unchecked, enable and apply, verify after Activity recreation, and restore defaults. Tests the real preference UI, not rain pixels, frame rate or device thermals. |
| `fieldControlsDetached` | `FIELD_CONTROLS_DETACHED_NATIVE_PASS` | Detached native MotionEvent stream cancellation, SeekBar accessibility value/action, and Canvas hotbar focus vs selection checks. No activity launch, screenshot, active viewport, physical fold, hardware controller or spoken TalkBack claim. |
| `fieldRouteSeed` | `FIELD_ROUTE_SEED_SMOKE_PASS` | Vitrial Road prefills editable signed seed −8 and can be canceled without any slot creation. Then First Light Below prefills seed 6, which is committed only after a separate Create. Requires fresh disposable app data. |
| `materialInspection` | `MATERIAL_INSPECTION_SMOKE_PASS` | Includes opening a tracked but unavailable Kindle recipe directly, preserving the paused clock and never crafting. Detached large-text checks also verify the recipe reveal and existing Ready-only behavior. |
| `portableDocumentContract` | `PORTABLE_DOCUMENT_CONTRACT_SMOKE_PASS` | Checks both native single-document intents, rejects ambiguous URI payload shapes and exercises the bounded cancellation/IO lease. Never opens a document provider or validates actual file-picker execution. |
| `workshopReadyFilter` | `WORKSHOP_READY_FILTER_SMOKE_PASS` | Native Workshop checks include a wrapping, non-actionable last-craft receipt at detached 320dp and 690dp widths with 1.7× font scale. These measurements do not represent a physical fold or spoken TalkBack output. |
| `moonCanvas` | `MOON_CRESCENT_CANVAS_PASS` | Native software Canvas bitmap assertions using two sky colors. No screenshot artifact, live traversal, GPU measurement, or foldable claim. |
| `rainfrontCanvas` | `RAINFRONT_NATIVE_CANVAS_PASS` | Offscreen software Canvas checks that static overcast shade affects the actual wet sky band only and does not penetrate a roof, draw in dry columns, or stand in for a live gameplay capture. |
| `trailCampCanvas` | `TRAIL_CAMP_NATIVE_CANVAS_PASS` | Offscreen software Canvas checks for a quiet camp fitting at 12, 24 and 40 px. A camp alone must not use the installed lamp palette; only the separate fitted lamp adds those colors. This is not a captured live scene. |
| `trailFlagCanvas` | `TRAIL_FLAG_CANVAS_PASS` | Offscreen native Canvas assertions for the pole contrast, forked silhouette, bounds and three backgrounds. Compiling the test does not establish a device or screenshot pass. |
| `glassbackOpen` | `GLASSBACK_OPEN_NATIVE_SMOKE_PASS` | Disposable seed-one save. Observe a real warning and the expected loss of one Resolve at release in open ground; confirm the tile and stock are unchanged on reopen. |
| `glassbackCover` | `GLASSBACK_COVER_NATIVE_SMOKE_PASS` | Separate fresh disposable seed-one save. Real right-thumb Aim and a second Use pointer must place one Earth during the warning; require the covered result, unchanged Resolve, journal unlock and saved barrier. This does not capture screenshots or qualify a physical device. |
| `hazardCaption` | `HAZARD_CAPTION_NATIVE_MEASURE_PASS` | Measures narrow warning copy with the actual HUD typeface at three text scales. It checks that the protective action comes first under truncation. It does not prove Android speech or physical viewport behavior. |
| `installedLamp` | `INSTALLED_LAMP_NATIVE_SMOKE_PASS` | Native offscreen Canvas assertions for compact 8–14 px lamp geometry, weather parity at those scales, and the full-size fitting. No live screenshot, GPU or foldable claim. |
| `heldBuildTouch` | `HELD_BUILD_TOUCH_SMOKE_PASS` | In fresh data, two Earth are earned in the fixture. A normal Tool tap selects Earth, a separate finger long-presses Tool while the right thumb aims, and deliberate Use places only the drawn target. A second Use without aim leaves one Earth, and reopening verifies both the block and the remaining stock. APK compilation is not evidence that touch routing passed. |
| `focusedTrailmark` | `FOCUSED_TRAILMARK_NATIVE_SMOKE_PASS` | In a fresh seed-two world, walk to and mark two points, return to the first, then choose Follow on the second. Survey must point right rather than reverting to the mark underfoot. Reset to nearest and verify the paused clock remained unchanged across the panel sequence. Compilation is not a native pass. |
| `miningStatusA11y` | `MINING_STATUS_A11Y_SMOKE_PASS` | Fresh test data uses one earned Moss edit and a synthetic full Earth stack. Two truly held native pointers must keep the real stock denial in the gameplay accessibility node across 30 advancing sampled ticks. Positive Tool announcements before and after qualify the listener; the denial itself must not announce repeatedly. Releasing Use while Aim remains hides the denial. Reopen verifies the same stock and journal. No production save is touched. |

The qualified screenshots are created only after the modal witnesses pass and are not sufficient without successful instrumentation completion. The standard APK must not carry the instrumentation or evidence files; retain screenshots and logs separately with the exact commit and APK SHA-256 values.

For `heldBuildTouch`, `focusedTrailmark`, and `miningStatusA11y`, the local `tools/smoke_exploration.sh` is a guarded shorthand. Provide exact matching debug and instrumentation APKs named `Vesperwake-debug.apk` and `Vesperwake-instrumentation.apk` with `SHA256SUMS.txt`, a fresh verified QEMU emulator, and a new evidence directory. Set `VESPER_EXPLORATION_DISPOSABLE_EMULATOR=1` and pass the scenario, artifact directory, and evidence directory. Run each scenario on a fresh emulator instance. The wrapper refuses existing standard or preview packages; it never clears, replaces, or uninstalls them. Its fake-ADB tests exercise guard behavior only and do not qualify either Android scenario.

Exploration evidence records the focused world View’s visible width and height, smallest screen dp, and density both before and after the scenario. The runner defaults to `observed` and checks that the two measurements agree. Optional `VESPER_EXPLORATION_GEOMETRY=compact` or `wide` asserts a bucket from those measurements; it does not configure the device. Here “wide” only means the measured view is wider than tall. Neither the bucket nor the view alone proves a separating hinge, a physical fold, or full touch target availability.

The guarded runner also needs Android SDK build-tools 35.0.0 (`ANDROID_SDK_ROOT`, `ANDROID_HOME`, or `VESPER_EXPLORATION_BUILD_TOOLS`). It stages a bounded copy of the exact pair, checks the recorded hashes, and verifies the debuggable game and instrumentation identities, target, runner, and matching SDK-verified debug signer before installation. That inspection and its mocked tests do not replace the Android run or prove the owner's production signature.

The `keyLease` scenario also focuses the native Tool button, holds a separate
movement key, and passes real Android Space down/up events through the Activity
dispatch boundary. Tool must activate once on release; the gameplay controller
probe separately verifies that native Space does not trigger a jump and that a
game-owned Space is still released after focus changes. Compilation alone does
not qualify this native dispatch scenario.

The same guarded wrapper can run `trailCampCanvas`, `rainfrontCanvas`,
`portableDocumentContract`, or `fieldControlsDetached` on the disposable emulator.
Leave geometry set to `observed` for these detached tests: they do not
witness a live viewport, fold, or document picker. The wrapper verifies their scenario marker and successful
instrumentation exit, refuses a claimed viewport witness, and records
`detached-native-fixture` in `evidence-scope.txt`. A successful exploratory
world run instead records `measured-world-viewport`.
