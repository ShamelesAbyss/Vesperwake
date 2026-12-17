# Switchback Step: three-Stone construction

A Switchback Step places a lower tread at the chosen tile and a higher tread
one column to the side. The high side is a two-block stack. It uses exactly
three carried Stone. No new tile, item instance, save field, generated
terrain rule, or change to Camp or Pilot Cut is involved.

The world preflights all three editable, reachable, empty cells. Both bases
need support, each tread needs two cells of headroom, and none can intersect
the player. It computes the net canonical journal change before spending.
Restoring natural Stone removes its edit before adding new entries. Success
changes the terrain epoch once; refusal changes neither stock nor terrain.

In the host route, pristine seed −117 earned the needed Stone through
aimed mining. One previously mined natural Stone was restored canonically.
The player then reached both treads and returned to the original floor;
reopening the save preserved the structure and the scripted landings exactly.
Mirror, occupied/unsupported/headroom, body, insufficient stock, world edge,
and journal-limit checks have separate controls. Saturated stock and edit
tests construct their bounded fixtures explicitly; the positive route
does not grant stock or transplant a player pose.

A preview is not a transaction. The bounded one-shot lease matches the drawn
three-cell footprint, mode, controls, pane, and fixed-tick age before
allowing a worker to attempt exactly that target. It cannot place a block on
its own. The detached Canvas painter draws all three cells in the supplied
playable rectangle or none. Its native bitmap proof compiled; it has not run
on Android. Fieldwork → Switchback Step arms the construction without changing the
equipped tool. Aim at the lower tile and explicitly press Use while all
three cells show the ready outline. While armed or queued, ordinary tools
cannot act; after a queued use, the same held aim cannot turn into automatic
mining. Reopening menus, leaving the playable pane, changing equipment, or
changing to another camera view does not carry the preview across.
No route or device-performance guarantee is made by the preview. The
Android source and test package are compiled separately from runtime
qualification; the host checks are not a native Android playthrough.

The dedicated debug instrumentation scenario is `switchbackWorld`. It
requires a disposable Android emulator with fresh application data; it
rejects existing world slots and non-default control preferences. The
scenario sets up a legitimate host-earned seed −117 save, uses the real
Fieldwork row, aim touch and Use action, and checks canonical save readback.
The setup is not a native mining proof. A compiled test is not a passing
test: look for both `SWITCHBACK_WORLD_NATIVE_PASS` and successful
instrumentation on the exact app/test pair before recording runtime evidence.

The Field Pack distinguishes carried Stone, missing Stone and the actual
Press Stone recipe cost. A short pack can open that exact Workshop card;
a sufficient pack can arm a site preview. Both are read-only until the
player explicitly crafts or commits construction. Stock readiness does not
imply that a particular site is reachable, supported, or clear.

A separate deterministic property sweep used 48 signed seeds with naturally
mined Stone: among 6,052 bounded site attempts there were 26 builds and
6,026 refusals. All refusals preserved the exact save bytes and terrain
epoch. All builds spent exactly three Stone, preserved unrelated stock and
pose, and reopened byte-for-byte. Four restored one naturally mined Stone
to the canonical terrain; the other 22 added three edits. These counts
describe the enumerated host fixtures, not the probability of finding a
site in normal play. The dedicated Android scenario adds an actual
touchscreen cancel branch and an optional capture after a witnessed build;
its package compiled, but neither that cancellation nor capture has run.

**The Way You Made** is a one-session Journal entry. It does not unlock
anything or change a save. The observer begins only after a paid build
while the player is standing wholly over one original ground cell. It
records a lower tread landing, upper tread landing, lower tread landing,
then grounded return to that original cell. Passing above the treads,
omitting the upper one or stopping on the steps is not enough. A missed
simulation tick, different world or any intervening terrain edit resets
the attempt rather than guessing what happened. The route is verified
in the host simulation; no current Android run is implied.

[Listen to the original return cue](evidence/genesis/the-way-you-made-generated.wav).
The two rising stone taps and low settling pair are deterministic PCM:
7,938 mono samples at 22,050 Hz (0.36 s), raw peak 2,485, with silent
endpoints. All eight pre-existing cues are byte-identical. This cue is
requested only on the newly witnessed return, not on placement, preview,
load, or a failed attempt. Android still uses its optional foreground
audio/focus path. The file is generated audio, not a device recording.

When opened from that specific Field Pack shortcut, Press Stone may
offer **Set quantity for Switchback**. This button appears only when the
full missing amount can be pressed and requires more than one batch. It
sets the shown quote; it does not submit a craft or affect other recipes.
A separate Craft button still requires an explicit action and a valid
worker-side recheck.

### Checking the ground without scanning the same collision twice

The observer only accepts a settled body whose left and right collision
edges are in one column. If the already-read non-air footing is inside
the exact integer interval used by the downwards collision probe, it
already proves that the probe would hit. The old query remains the
fallback outside that interval, preserving floating-point edge behavior.
An independent reference compared 7,488 real fixed-tick poses from 13
seeds, including 1,466 confirmed grounded poses, 4,520 with nonzero
vertical velocity and 3,893 straddling a column boundary. These categories
overlap. Every result and save matched; no physics rule changed.

A separate host counter experiment used disposable Kotlin 2.1.21/JVM17
copies. It incremented counters on entry to `tile`, `natural`, and
`blocked`, leaving their prior logic intact. It reused the exact earned
seed −117 fixture in `SwitchbackStepChecks`, ran four 31-steering + 30-idle
legs, and reset the counters after arming. The sample called the observer
twice per tick and required the second call to be inert. The six measured
host figures are method entries, not time or physical frame rate:

| 244 ticks | Tile lookups | Natural queries | Collision calls |
| --- | ---: | ---: | ---: |
| Same built save; observer unarmed | 2,950 | 2,808 | 1,222 |
| Active observer, old full collision probe | 3,462 | 3,066 | 1,350 |
| Active observer, known-solid interval check | 3,078 | 2,809 | 1,222 |

Both active variants completed the same entry once and preserved exactly
the same terminal save (body CRC32 488641673). An idle unarmed control
and a deliberately once-per-tick invalid preview probe did not change
between variants. Their counts do not imply Android's display callback
frequency, visual frame pacing, or Tensor performance.
