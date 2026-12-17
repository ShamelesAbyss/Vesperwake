# Fieldwork and the Survey Table

A developer checkpoint joins two independently verified workspaces: Fieldwork and Living World. The standard Field Pack, Workshop, controls, local slots, original terrain, cold-start generator and saves keep their existing design. Warehouse quantities are exact and worker-validated; the original First Hearth signal is only for successful craft orders. The blueprint cannot start, edit or replace a world.

In debug builds only, open **Info → Journal → Survey table**. Select a measured column by touch, keyboard or the native sample buttons. The exhibit stays explicitly marked as a blueprint; its 48 columns come from the fixed Tiny-world sample plan, not the currently running slot. A narrow layout presents the same exact values as text. Production does not expose this route.

The compiled Android `surveyEntry` scenario opens the real debug route, samples the paused modal clock, captures the displayed panel and checks for one ordinary tick upon closing. Existing `fieldPack`, `packQuiet`, `earnedCraft`, `earnedBatch`, `surveyPanel` and `surveyLegend` scenarios remain independently selectable. This checkpoint has not executed those merged scenarios on a device or emulator.

Local verification: combined source compiled against Android API 35 with generated resource identifier stubs. Fifteen actual Kotlin host entrypoints passed, including 512 seeded Sandbox regressions, 864 real contour values, 338,325 unchanged V1 cells, batch/save integrity and the sampled return-route controls. This is not a production APK, device or performance qualification.

No remembered user saves, signing keys, release assets, README or memorial content was modified.

## The Deep Stair

In the targeted seed -19 controller test, the starter pick reached the
first natural Lumen nine tiles below its original surface. Four jumps with
two supported placements each used four naturally earned Stone and four
Earth. One final jump returned to original moss at tick 582, with both the
ore and harvested moss retained. This proves one planned round trip, not
a general climb guarantee or human touch-input timing.

A specimen resize invalidates any pointer anchored to the old geometry.
A collapsed graph also loses keyboard focus while native text navigation
remains available. This native assertion and a neutral-control resume
check compile; a physical fold and hinge-aware modal placement have not
been qualified.

## Follow a trailmark

From **Survey → Manage**, choose a trailmark by its number and map position, then choose **Follow**. Return to Survey for the current hint. **Use nearest mark** clears the selection; choosing **Remove** on the mark clears it only if it was followed. These choices last for the current play session and do not change a save.

The hint covers up to 16 tiles on the same level with clear body and head space and solid support. If that route is unavailable, Survey names the followed mark and says there is no clear level route instead of choosing a different mark. A visible forked flag identifies the reachable mark without relying on color. This is local walking guidance, not a promise of safety, a jump route, or navigation between levels.

A host regression uses a real seed-two walk: after passing a nearer mark, the chosen mark remains the destination. A placed wall blocks the route without changing the selection; removing the wall restores the hint. The Android dialog and Canvas behavior still require a device test.

## Hold build aim (optional)

In **Info → Controls**, enable **Hold Tool to keep Earth or Stone aim for one Use**. Select Earth or Stone and aim, then long-press **Tool** while still holding the aim. The ordinary short tap still changes the tool, and the dock layout is unchanged. Once held, you can lift the aiming thumb before jumping or pressing **Use**. Pressing Use attempts just the last ready cell shown by the reticle, once. An unseen update cannot silently move that target. If the ray has moved or the target is no longer valid, it does not place a different block. Long-press Tool again to clear a held direction.

The held direction is temporary; changing tools, starting a new aim, opening a menu, moving or zooming the camera, losing focus, or leaving the world clears it. There is no hidden idle timer that consumes a later input; only a fresh drawn reticle can authorize Use. It never mines, crafts, or spends material without a successful explicit placement. A native accessibility action exposes the same optional hold/cancel operation.

The seed-six worker regression verifies that the first ready ray is on jump tick four, and an intervening terrain change causes rejection without Earth being spent. The opt-in instrumentation `heldBuildCore` executes the same worker fixture. It does not exercise long-press or multitouch routing; those, TalkBack, and physical folding still require device tests.

A **trail camp** uses one Moss and one Stone and needs two *naturally open*, supported tiles. Ordinary blocks may still be placed in suitable space you dug out, but that does not make those blocks a camp. Site refusals now distinguish reach, stock, occupation, excavation, footing, player overlap, and terrain edit capacity. Refusal does not spend materials or change the save.

The mining indicator belongs to the exact block receiving work. If you shift from a partly mined Stone block to untouched Earth, the Earth indicator begins empty and advances only after its own mining ticks. This changes feedback, not mining costs or behavior.

## What a wall can stop

A Glassback’s ordinary warning needs a clear tile path. If you put solid cover in that path while the warning is active, the warning runs its course and the strike can be stopped without costing Resolve; the HUD says **Cover stopped the strike** only when a live strike was stopped. Removing the cover first reopens the path rather than keeping protection. Existing dodge and open-ground warning timing stay unchanged. This is a local checked interaction, not a guarantee that a camp is safe or a change to the separate Bell Below encounter.

Wildlife still uses the same first non-air tile in each nearby column, including player construction and excavations. Ground searches reuse the column’s terrain height instead of evaluating it for every row. A host differential checked 42,752 signed, natural, edited, and boundary columns. This change does not move creatures differently and is not a measured device frame-rate improvement.

Once cover actually stops an ordinary Glassback strike, the Field Journal records **Where Stone Stands** for that visit. A missed warning, a dodge, or merely standing behind a wall does not unlock the entry. It teaches the observed cover rule without changing the separate Bell Below trial.

### Workshop transaction feedback

The Workshop can show the last processed craft for the currently open field session. A receipt appears
only after the simulation handles a request, never from a quantity preview. It explains what was
spent and made, or why a refused attempt spent nothing. For Kindle Lumen, the receipt distinguishes
gross output from additional Lumen in the pack. It is read-only and cleared when the field session is
replaced; it is not an additional inventory or a save-format change.

The core checks start from natural seed-six terrain, mine the ingredients with actual tool rays, refuse an
oversize order without changing the save bytes, then craft and place two lamps. They reopen the exact
committed slot, verify both sources of light, and recover one by mining. The Android scenarios separately
cover Workshop receipt layout and successful UI transactions when run on a device; a built APK does not
establish those results.

### Trail Camp in the Field Pack

The Field Pack lists held and required Moss and Stone. This stock check does not reserve materials
or certify terrain. Choose camp site only arms the existing Aim and Use action. The simulation still
checks the live stock, reach, both open natural tiles, structural footing and body clearance before it
spends anything. The cost is defined once for the quote and the actual debit. No carryable camp item
or additional save data was introduced.

The host simulation test uses naturally earned Moss and Press Stone, tries an unsupported site
without changing any save bytes, commits a valid site exactly once and checks v3 save round-trip.
The native code includes a compact large-font probe for the two stock states; no physical fold or
Android input claim is implied by compiling it.

### Material-to-recipe navigation

A material detail can open a filtered tracking chooser. It uses catalog recipe identities, showing
Kindle once where Lumen is both consumed and produced. The chooser changes nothing until confirmed;
Back returns to the same material. Tracking does not reserve ingredients, equip a tool or craft.
The ordinary Workshop chooser keeps all recipes and its clear-tracker option.

### Returned ore versus an installed lamp

Returning Lumen to the exact tile it naturally came from restores ore. It spends the carried piece
but does not create a lamp, set the lamp journal witness or play the lamp-settle sound. Putting Lumen
in a different valid cell creates an installed lamp. Feedback is based on the cell actually committed
by the worker, not the reticle; the terrain, payment and save format are unchanged. A seed-six host
test exercises both choices with genuinely mined stock and verifies their light and survey distinction.

The Field Journal’s optional “Keep a Spark” reference reads its costs from the same recipe and
construction definitions. It explains why carrying starter Lumen matters before choosing between
a placed lamp and resupply; reading it never advances a milestone or changes stock.

### Terrain clue search order

Survey Line and Listening Reach enumerate only offsets on the current Manhattan ring. This
preserves the radius, row and column priority, including ordered early returns and exact tile reads:
a full outer search checks 145 offsets instead of visiting 969 square-loop candidates; a full
inner search checks 40 instead of 164. The seed-four Survey Line still resolves to the same ore
after 49 terrain/provenance reads. These are host algorithm checks, not Android frame-rate or
device benchmarks.

The explicit Echo scan remembers already examined cells for the duration of one
bounded search. Ordered first matches, range, cost and cooldown stay the same.
In a fixed host sample of 7,210 scan positions over 48 seeds, the result was
identical for all 399 discoveries and tile reads fell from 344,918 to 129,761.
Placed lamps were excluded as before. This is query work for Echo, not a
device, audio or rendering performance result.

### Light Kept

A safe, deliberate rest at a Lantern Perch opens a small journal trail. Travel
beyond the installed lamp’s pulse, open the Survey at its mid or outer bearing,
then return and rest at the same perch. This uses the existing one-pass survey
and bears no claim about a traversable route. The lamp must still be part of
the registered perch; another lamp, a natural vein, or an out-of-date Survey
reading cannot count. The journal is scoped to the current play session and
changes no save bytes or rewards.

The seed-four host fixture stages starting position and supplies, then uses actual
construction, movement, installed bearings, and safe-rest admission. Native UI
wiring compiles but has not been exercised on an Android device.

Home Tone is the procedural sound cue reserved for the completed return. The
0.44-second calibrated WAV has quiet endpoints and a lower measured sample
peak than the lamp placement chime. It uses the existing sound and haptic
controls. The local waveform test is not a playback measurement.

Before an expedition has any installed lamps, dusk moth sightings and beacon
queries skip their spatial searches. This uses the original installed-lamp
count, reconstructed from canonical terrain on v1–v3 load. Natural ore cannot
open the path. The unoptimized empty dusk scan used 221 membership checks;
two-lamp placement, both removals and cold save reload give the same sightings
and bearing as the full scans. No device-frame claim is implied.

A separate seed-six replay starts at the natural spawn at tick zero, with no
supplies, transplanted pose or clock edits. It earns the pick and natural Lumen,
climbs back on eleven tool-ray-validated steps, presses camp Stone, builds the
actual lit camp, leaves its pulse and safely returns. The observed rests fall
at ticks 1245 and 1427. This verifies the engine sequence, not touch input or
the route a newly learning player would choose.

### Under the Eaves

An explicit Survey can add a session journal observation when the same installed
lamp behind its bearing has a real sheltered mirror moth. It samples the
existing ecology only on that request, shares the pause- and owner-bound Survey
acknowledgment, and grants no inventory or permanent progress. The message is
a simulation observation, not a line-of-sight or on-screen visibility claim.

The seed-six natural-spawn replay keeps its original earned lamp while
advancing the real world clock. The local lamp column is rainy at tick 6480 and
has a qualifying sheltered moth; at tick 7200 the player is in rain but the
lamp's column is clear and does not qualify. An unlit world and a stale sample
also fail. Reading and recording the sighting do not change save bytes.

A nearer fork of the same earned route verifies an open perch and nearby roof
with a tool ray to the cell. At the same pose and lamp in clear weather, the
moth orbits rather than sheltering. Mining that exact lamp eliminates the
sighting. These are terrain and query results, not proof of a rendered frame.

Survey’s escape hint also covers natural cavities: a fall through open air
does not earn blocks. On seed −117, eight actual cuts drop the player to
footing row 22. Spending those eight blocks leaves the original surface out
of reach of a normal jump. Mining three reachable sidewall stones without
lowering the floor gives enough steps; the player returns to intact moss at
tick 1259. This is an earned, repeatable route on one seed, not a global
softlock diagnosis, a route planner, or a universal escape guarantee.

## Rain follows the land

The renderer samples which nearby world columns are raining for the current
weather episode. The player-side weather indicator and ambience still describe
the column the player occupies. A short diagonal streak does not cross into a
clear column or paint through intervening solid corners.

When moving rain is enabled, a rainy view additionally verifies actual sky
above the visible tile crop. A roof does not stop protecting the cave if the
camera scrolls below it. Checked sky columns are reused with the same immutable
raster and terrain epoch. Clear views do not request the extra scan. Reduced
motion skips animated rain but keeps a stationary sky shade at a mixed front
when the highest visual preset has the same bounded sky evidence. This consumes existing world data and does not change weather,
lamp provenance, growth, saves, or creature behavior.

Host checks reproduced a naturally covered cave and an earned, constructed
offscreen roof, including removing the roof after save/reopen. The index agreed
with an independent vertical scan on 77,760 cells. Native rendering and
physical-device performance have not yet been qualified for this change.
