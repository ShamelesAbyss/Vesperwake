# Field actors: worn gear and warning silhouette

The surveyor's front hand now reflects the current selected tool from the
same observed state as the hotbar. Mine mode shows the original field
pick or an actually earned Mossbound Pick. A nonempty building-material
selection shows a small Earth, Moss, Stone or Lumen piece. An empty
selection, an unsupported mode, or a frame still showing the old mode
draws nothing in that hand. A carried Lumen picture is not a placed lamp
or a new lighting emitter. The rear lantern and actor collision are unchanged.

The existing seed-6 route verifies the gear with actual gathering and
crafting, not injected ownership. It covers pre-craft Mine mode, earned
Mossbound Mine mode, nonempty alternate selections, exhausted materials,
and read-only save bytes.

The Glassback's plate silhouette keeps its real recorded floor and eye.
Its actual WARN intent raises three small ridges and warms the plate color.
The shape cue means the visual state is not color alone. It uses no
time-interpolated position and does not alter the Glassback encounter,
its range, telegraph timing, strikes, guard, or cover. The normal HUD
and announcement paths still indicate the specific active warning.

The opt-in debug `fieldActorsCanvas` scenario packages detached bitmap
checks for both actors. It checks unchanged idle gear, mirrored equipped
palette, nearby footprint only, and both Glassback silhouettes, with no
full-game or platform claim. The scenario was compiled, not executed on
an Android device. A source-derived raster was separately used to compare
the two Glassback outlines, not as gameplay evidence.

## Groundspark: a small, honest mining cue

A completed mining action can release one current receipt into a small
cosmetic burst, colored by the actual tile. Refusal, partial work,
canceled inputs, wrong mode or a stale control scope cannot emit one.
The render checks the committed cell is still air and on screen, then
draws the burst below the actors and alert overlays. It expires after
16 fixed simulation ticks. Android's disabled-animations setting and
the critical cosmetic budget suppress it; the reduced budget halves
the six-fragment cap. It emits no in-world light and adds no inventory,
physics, terrain or save work. A text receipt remains available even
with movement effects and sound disabled.

The host mined actual seed-6 Moss and Earth, checking in-progress and
duplicate actions, exact ages, scope and bounds, and byte-neutral reads.
The package includes a detached four-material Canvas proof, compiled
but not yet run on Android.
