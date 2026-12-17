# Lantern at the Threshold
## Vesperwake v0.0.1 candidate · Operation Genesis

**A development checkpoint, not an official release.** The owner-signed
APK, installation evidence, and gameplay captures must be qualified and attached
before these notes are promoted. No download link or release date is implied.

### Leave a light worth finding

Start in Lanternfen, learn the land by what you can reach, and turn carried
Earth and Moss into the tools and footing that let you go deeper. Mineral light
is part of the world rather than a decoration: naturally embedded Lumen,
carried Lumen, a light you install, and a temporary Wisp have different rules.
A bare Trail Camp has a dark fitting, not a pretend lamp.

- **First field shift.** Mine, place blocks, press Stone, build a Mossbound Pick,
  and use the Workshop for real inventory transactions. Field Pack lists your
  tools and stock, explains which camp supplies are missing, and tracks a
  selected recipe. Open that recipe directly in Workshop, without spending
  or reserving anything. Mining names a successful pickup even with sound
  off.
- **Light Kept.** Rest at a lit Lantern Perch, travel beyond its lamp's range,
  then open Survey on your return while that same lamp is 5–12 map tiles away.
  Rest at that perch again. A bearing points toward the lamp, not along a route.
  Likewise a blocked route to a selected trailmark can report the mark's
  relative position without claiming there's a way to walk there.
  **Under the Eaves** records an actual mirror moth sheltering at a surveyed
  lamp in rain. Both are local session observations rather than saved rewards.
- **Two optional routes.** First Light Below and Vitrial Road fill the
  editable seed field, but neither starts a world. Vitrial Road starts in
  the Fen, with the Steppe lying east. It does not grant equipment or
  guarantee clear weather. Only Create commits a new vacant slot. The
  Vitrial Road Journal entry records a completed clear-night crossing and
  return; it is a session observation, not inventory or a saved reward.
- **The Two Lights.** The intact natural Chime Arch and your own Lantern Perch
  can both be reached during one expedition. Preserve the arch's stone
  shoulders and find separate Lumen for your lamp.
- **Work with the terrain.** A real Pilot Cut opens a supported two-cell bore
  when its headroom and materials are present. A **Switchback Step** makes
  two treads from three carried Stone. Aim and inspect all three sites before
  pressing Use; no stone is spent when the footprint becomes invalid.
  [Construction checks](GENESIS_SWITCHBACK.md) document an earned, saved
  and reopened example. The Bell Below is a bounded
  expedition trial, not a claim that the entire game's combat and progression
  are complete. Nearby weather belongs to its actual map region. Rain stays
  outside caves even when the roof is above the camera.
- **Mobile controls.** Floating Move and Aim operate separately; normal touch,
  gamepad, and keyboard have distinct routing. Reduce weather motion keeps the
  weather rules while hiding moving streaks. When no safe play pane fits, play
  pauses rather than letting the expedition advance out of view. This behavior
  does not yet constitute physical Pixel Fold qualification.
- **Moonwake.** Quiet night, rain, and the new **First Color** clear-dawn score
  use original synthesized sound. Nothing is recorded or sent to a service.
  Audio still follows the optional sound setting and Android audio focus.
  **Under Stone** quiets the rain score only after 24 completed simulation
  ticks under terrain cover, avoiding rapid changes while crossing a roof
  edge. Exterior weather stays the same. Clear Vitrial Steppe nights have a
  separate original glass-toned cue, **Vitrial Hush**. The score chooses one cue
  from weather and biome state, with no overlapping ambient streams.

### Save and return

Expeditions are local. Export copies the last committed file, not the unsaved
run. Restore reads and verifies a selected `.vwse` and requires confirmation of
a vacant nonlegacy slot. It does not open or overwrite another expedition.
An interrupted restore may leave files in the selected slot for inspection;
it does not replace another expedition. Host storage tests covered older save formats, cancellation and a
destination becoming occupied. The real Android system picker still requires
an on-device qualification run.

A debug APK signed by another key cannot update to the owner's signed APK.
Do not uninstall or delete existing expedition data to overcome that error.
See the separate [installation and backup instructions](GENESIS_INSTALL_AND_SAVES.md).

### Evidence available before release

- Kotlin host checks reproduced earned Light Kept on seed 6, the full Two
  Lights expedition on seed −8, and a Pilot Cut that stayed traversable after
  reopening on seed −117. The long-run save check compared 192 checkpoints
  across three fixed-tick routes.
- The standard Android APK builds and lints locally, including the standard
  instrumentation package. **Compiled is not installed or device-tested.**
- The standard app renders through Android Canvas. Vulkan has separate
  software-driver readback evidence, including a four-layer texture batch
  matched against an independent pixel oracle. The [Field Atlas](GENESIS_VULKAN_HOST.md#field-atlas-real-terrain-separate-software-render)
  reproduced 4,096 exact pixels from four authoritative terrain grids,
  including an earned, saved, and reopened roof. A shared 16-byte layout keeps
  host and optional Android Vulkan atlas inputs consistent. This is not Android
  Vulkan rendering, gameplay footage, or a Tensor/PowerVR performance result.
  Local Diagnostics can sample wall time spent in the app draw callback; it
  cannot measure GPU execution or display presentation.
- The application targets Android API 35 and has a minimum of API 26. A support
  range from the manifest is not a claim that every device or fold posture has
  been tested.
- Night, rain and dawn waveform checks verify sample format, bounded output and
  repeatability. They do not verify device audibility.

### Required before official publication

1. Pass hosted Android CI for the exact intended main source.
2. Build the standard APK with the owner's production signing key and verify
   the pinned signing certificate, application identity, and version code.
3. Install that exact signed APK on the qualifying disposable Android target;
   run gameplay and save/reopen checks, then retain actual gameplay captures.
4. Publish the fixed source tag, detailed release notes, signed APK and
   SHA-256 checksums together. Download and verify the published bytes.

Until those gates pass, keep the existing main and release history intact.

### Survey guidance detail

A map-tile match is not necessarily arrival. Survey distinguishes “on this
map tile” from “standing at” a trailmark, using live player footing.
The host test checks same-tile jumping, return to the original mark,
following a different mark and removing its footing. The corresponding
standard Android scenario compiles; current device execution is still
required. Trailmarks remain session-only.

Survey first looks for an installed Lumen beacon. If there is none within
its 12-tile search range, it can report a structurally intact unlit Trail
Camp within eight Manhattan tiles. It names the direction to the stone
side, not a route or promise that a rest is currently possible. This is
one read under the same owned Survey panel, not a per-tick search. The
seed 6 host route verifies the earned camp, exact direction, byte-neutral
inspection, intact reopen, missing Moss or footing, and preference for the
installed lamp after it is added.
