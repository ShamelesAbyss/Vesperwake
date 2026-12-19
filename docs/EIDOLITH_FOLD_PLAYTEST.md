# EIDOLITH Fold playtest (internal candidate)
This development branch is not a release. It does not replace the installed Vesperwake game, use its save directory, or use official signing credentials. The hosted staging job may report package checks, but does not publish an APK or establish Android runtime success.

The isolated app's normal launcher enters the seed-8 gameplay Field on Android 10 or later, with its own slot namespace. The renderer label is based on a current visible terrain draw, not configuration or fence completion. “EIDOLITH Vulkan terrain” still includes Android Canvas gameplay composition. Canvas recovery, unsupported rendering and waiting are not native passes.

## Qualification and owner flow
1. Verify the APK hash and safe package shape, then install only the candidate on an approved disposable Android runtime. Start its normal launcher without a second APK, injected test factory or test launch extras. Require observable current native terrain and confirm the candidate's normal controls.
2. Mine a reachable tile, check inventory and use Pause → Save and reopen Fold test world. Verify the previously observed edit and inventory in the fresh Field, and a current renderer observation after reopening. Keep same-process reopen separate from a clean-process continuation.
3. Confirm that Pause → Export EIDOLITH gameplay report opens Android's document picker and that the exact selected report file can be read. The app never uploads it. No ADB, root, debugging setting, account sign-in or storage permission on the owner's phone.
4. After handoff, play folded and unfolded, pause/resume and record any fallback or visible regression. For useful sustained evidence play for at least three uninterrupted minutes in one stable layout after settling and export the report after testing. The report counts app redraw intervals and Android thermal severity, not display presentation, temperature in degrees, exclusive native rendering or GPU timing.

## Interpreting pacing in the exported report

- `longest_uninterrupted_ms` is the longest retained stretch of app redraw intervals after a five-second warm-up, with the same attributed terrain backend and no observed break. It does not prove a fixed display mode or sustained panel FPS.
- The app samples Android's reported display mode and viewport on its roughly one-second diagnostics poll during visible gameplay. `display_changes` counts differences between those observations. Mode changes between polls can go unobserved, and a detected change may have started before the next sample. `last_sampled_display_mode_millihz` is the last reported mode, not a measurement of the panel's actual refresh or presentation.

## Warm launcher re-entry check (not yet run)

On an approved disposable Android runtime, open the preview, mine a tile, go Home and reopen it. Separately, use a runtime QA fixture to place the launcher Activity above the existing game Activity in the same task. Check that the existing game Activity remains active, Back never reveals stale duplicate gameplay, and Save and reopen preserves the mined tile and inventory. As a stock control, open the normal cinematic/menu and enter a selected world. This check needs neither a release APK nor access to the owner's phone.

No hardware, runtime or renderer-cutover claim is made by this document. Do not offer the APK until the exact packaged app passes the ordinary launch and export gates.
