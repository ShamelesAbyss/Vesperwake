# Lumen Wisp

The Wisp is a small, temporary survey light. It complements, rather than
replaces, a permanent lamp or Lumen Echo:

- A lamp is an installed block. It is paid for once, saved in the terrain,
  and can return a nearby Survey bearing.
- Echo reports an exposed natural vein through connected air.
- A Wisp travels through actual air, then lights the spot where it settles.
  It does not damage creatures, detect veins on its own, or become a beacon.

Choose **Lumen Wisp** in Craft, aim, and press **Use** deliberately. A valid
cast spends one carried Lumen. Aiming alone, an invalid or blocked cast, and
a third simultaneously active Wisp do not spend a charge. The effect does
not require switching the hotbar selection or equipping new material.

A Wisp travels for at most 26 fixed ticks and can linger for at most 180
additional active ticks. Flight checks the real sub-tile path and exact
terrain corners. Only a settled Wisp in air adds light. Stone stops the
light solver, and mere natural ore remains non-emissive under the normal
placed-lamp rule. Visible Wisp marks distinguish flight from settlement
using shape. They do not animate a fake timer.

The spent stock persists; the temporary source never enters the save.
Leaving the game or changing expedition clears the Wisp. An in-game menu
pauses its simulation rather than spending its lifetime in the background.
No new save schema, fuel refund, dropped item, or automatic equipment
change is introduced.

## Qualification

The original mechanics came from the preserved Wisp review (#51) and were
ported into the current terrain and light cache. Tests use both adversarial
synthetic fixtures and an independently earned seed-6 Lumen. The earned
route spends exactly one after actual ToolRay mining, proves no emission in
flight, confirms settled air and wall occlusion, and verifies source expiry
and saved stock on reload. The original natural-lamp and cave regression
suites remain active.

Host results and source-only Android results do not establish performance or
native gestures. Native input and Canvas tests must separately execute on a
disposable emulator before qualifying an APK.

A separate shortest-path oracle independently lights one source at a time
and combines their maximum contribution. It matched all 26,184 cells over
512 deterministic windows, including duplicate sources, stronger lamps,
solids, ordinary player glow, and emitters outside the window.
