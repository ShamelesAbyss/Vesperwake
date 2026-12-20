# Overdrive · no-ADB field route

This is a manual Android run. Record candidate revision, device/OS, selected world mode, seed/size, visual preset, and whether the device is charging. Use a disposable candidate save in the isolated package. Do not import a real save into an experimental generator. Repeat with the same seed and settings before comparing changes.

1. **Setup:** open the disposable **Continental Stress World** (slot three, seed 82, Medium in this build), then open **Pause → Field diagnostics → Start stress capture**. No upload occurs. Capture only starts on this explicit action, expires within 12 minutes, and does not add a playfield overlay.
2. **Minutes 0–2, surface:** move continuously through varied terrain, steer with both controls, and cross successive visible terrain boundaries. Look for missing tiles, duplicate scenery, visible freezes, or a blank surface.
3. **Minutes 2–5, edits:** dig downward and laterally; alternate mining and building across adjacent tiles. Turn rapidly while moving, place a distinctive marker, and continue long enough for it to leave view. Revisit it. Try active fauna, weather, and effects if present; note any unavailable features rather than marking them passed.
4. **Minutes 5–8, lifecycle:** during continuous movement fold/unfold at least twice, rotate once, briefly switch to another app and return, then resume rapid edits. Make sure controls and the same world recover; record black-screen duration or failure manually. Rotation/resize is not counted as physical folding.
5. **Minutes 8–10, sustained:** combine movement, edits and effects, saving once through the provided menu. Then use **Pause → Field diagnostics → Stop stress capture → Export EIDOLITH Diagnostics**. Android's document picker writes local JSON only; send the chosen file manually. Export before leaving the activity. A new activity starts with no capture.
6. **Reopen the same candidate world** and verify the distinctive edits are still present. Then open a different candidate slot and check for obvious state leakage. Record these as observed gameplay checks; the JSON does not apply a test verdict to them.

Compare `active_play` rows by matching world setup, posture, and actual backend. Rows tagged `surface_recovery` capture focused but unavailable surfaces; exclude these from active pacing comparisons. Gaps can mean paused/backgrounded, menu open, a missed sampler, or capture limit, not zero frames. SENTINEL callback intervals are not presentation or panel timing. A successful Vulkan present submission is not proof that the panel physically displayed a frame; GPU microseconds are only the last reported measured pass. Display mode Hz is an OS report, not measured FPS. Process PSS is not GPU memory, and Android thermal status is not temperature. Null values are not zeros. Device performance and fold recovery require device measurements.

## Companion content route

Astra's Water Road / Reed Regent / Chime Spire remains on the separate Classic
seed-8 expedition because its authored sites depend on that terrain. Open
Pause → Worlds, choose an empty non-Continental slot, and create seed 8.
Run Cut, Pry, Extract, Track, Salvage, Bind lamp, Build bench and Weave at
the local River Road prompts. Summon the Regent after reading the three
runes. Guard the warning, Strike the exposed seed, and Claim at victory.
Restore the seal, spin fiber at the mill, follow the Chime Spire east, then
return with glass grit to craft and use the wall hook. Measure this as a
separate run; do not describe it as generated Continental combat.

On Continental, the current six-tile material catalog projects generator
water as non-solid and lava as a non-editable barrier. No claim of native
water buoyancy or lava heat is made for that world. Existing renderer,
lighting, weather, common wildlife and actions stay on the gameplay path.
Runtime streaming uses requested viewports; the standalone scheduler and
region store are present but not yet the game's primary backing store.

## Isolation

The candidate starts in a fresh app-private slot under
`com.shamelessabyss.vesperwake.overdrive`. Install beside Vesperwake; do not
uninstall or import your production save. This candidate is signed with a
run-specific test key. Rebuilds signed with a different key cannot upgrade
this experimental app in place. No signing key is packaged or published.
