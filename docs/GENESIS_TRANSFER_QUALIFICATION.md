# Offline transfer: native acceptance matrix

Design only. No transfer UI is wired, no Android provider or picker was exercised, and
none of these would pass merely because an APK compiles. Keep the present debug app
smoke unchanged; use a separate eventual opt-in scenario on disposable QEMU.

## Exact seams and witnesses

- Enter through the real Survey → Worlds → Expeditions route, then the planned
  explicit transfer button. Keep `MainActivity.replaceDialog` / `presentModal` owning
  `Panel.WORLDS`; require a matching live dialog/request on each return. Use
  `MenuClockProbe` to observe a paused clock/revision (and a stable resumed advance
  only after closing), and follow current `GenesisSmoke` actual controls rather than
  injecting state from a production callback.
- Execute checks of the app-private slot directory only from a DEBUG fresh-fixture
  instrumentation install. Use `MainActivity.afterWorldLaneForDebug` to drain local
  storage work before decoding named files; an action that merely updates a UI label
  is not commit evidence. Hash fixture slots before/after if inactive; the active
  fixture may undergo its regular lifecycle autosave, so assert its ID, seed,
  inventory and terrain journal rather than byte-for-byte clock continuity.
- Separate the synthetic Android forecast from real SAF: a future test-only launcher
  may return cancel/malformed bytes or pause a read for deterministic races, but
  only a separately identified scenario that actually opens Android's DocumentsUI,
  reads/writes a disposable local document, and returns through the activity result
  qualifies platform plumbing. A provider timeout must be explicitly observed; do
  not infer it from the instrumentation timeout.

| Case | Native action / setup | Required result |
| --- | --- | --- |
| Cancel and return | Start Import, press Android Back in picker. Repeat with valid Preview opened but Cancel before choosing/confirming. | Same world selected; Expeditions stays owned/paused on return; no slot created, controls neutral until fresh input; dismissal resumes. During picker launch with an active Bell/Wisp, qualify the explicitly chosen policy (defer or suspend), not a promise that current ordinary pause retains them. |
| Stale result | Hold one test result after launch; recreate Activity while waiting and deliver old success, then start a genuinely fresh request. | Restored Expeditions only. Prior URI/draft is not committed or shown in the fresh request. Fresh result can preview, but neither result creates a slot without explicit confirmation. |
| Reject bad input | Synthetic stream or local fixture: valid extension with corrupted digest; valid but too large, short, wrong version; close/revoke during read. Include valid data with malformed filename to show filename never selects a path. | Native rejection unless contents verify; no destination/write or selected-slot change; no URI/path/payload in evidence; transfer controls recover. |
| Vacancy race | Preview a valid save, then create a separate valid same-seed world in the proposed target through a test-only WorldLane fixture using exclusive CREATE_NEW before confirming. Repeat with only .bak or .new present at the core boundary. | UI reports slot unavailable; destination originally occupied at commit remains exact, no replacement/switch, other slots unchanged. |
| Explicit success | On fresh emulator use a local provider/document fixture with a distinct seed and known inventory/journal. Preview verified seed/copy summary, explicitly confirm vacant named target, then return to Expeditions. | Modal did not auto-activate. Worker decoded target has exact verified original bytes; current name/selection and source unchanged. Later explicit Open and restart finds same world. |
| Export/readback | Pick a healthy committed inactive fixture and choose a new local document through real DocumentsUI. Verify actual file via matching returned document grant in instrumentation; cancel a second export. | Compare exact inner save bytes after envelope decode to committed fixture, check no source write; canceled export never reports success. Provider write failure must not produce a verified export receipt. |

## Future execution, only once implementation exists

Start a fresh disposable explicitly selected QEMU emulator. Adapt
`tools/smoke_key_lease.sh` safety guards: verify exact app/test APK pair hashes, pinned
serial plus QEMU property, reject existing game/test packages, no `pm clear`,
no install replacement, unique evidence directory. Install the exact standard DEBUG
and instrumentation APKs. Invoke the eventual **distinct** `GenesisSmoke` scenarios
through `adb -s <verified-emulator> shell am instrument -w -r -e scenario <name>
com.shamelessabyss.vesperwake.test/com.shamelessabyss.vesperwake.GenesisSmoke`, require
the exact per-scenario marker **and** successful instrumentation result. Test fixture
files and any external container must be created only within that disposable run.
Keep separate logs for simulated result-routing and DocumentsUI/provider qualification.
Do not ship workflow hooks, debug provider or debug test bridge in the production APK.
