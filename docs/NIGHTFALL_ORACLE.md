# Nightfall · The Oracle passage

## Following the violet sparks

Ascend by earning six compatible seals. After the Star Keeper, the deep shaft
guide lists the materials for the next encounter. The Keeper can also be
fought later. The Oracle requires Ascension and a Walking Furnace victory.

1. Take 2 earth, 2 stone and 2 Lumen into Infernum. Keep enough space in
   your stone stack for the descent. The Furnace takes 1 stone and 2 earth
   when you claim its relic.
2. Check the call button after the fight. If it already names the Oracle,
   you can stay on this landing. If it names the Walking Furnace again,
   look for a violet chevron pointing into one wall.
3. Tap **Cut E 1** or **Cut W 1** once. If the opening already exists, skip
   the cut. Follow **Walk E 1** or **Walk W 1** just one block on foot.
   The next call should name the Oracle of Ash. The lift and the Furnace
   rematch stay available on the original landing.
4. Keep 1 stone and 2 Lumen for the Oracle. Follow the combat prompts,
   strike the core during its opening and claim Oracle Glass. Step back to
   the original shaft before using Tongue lift. Return home to save.

When both sides are blocked, lift out and start one column over. A lamp,
protected deposit, retained wall edit, unsafe footing, wet opening or lack
of room for the entire cut can rule out a face. A natural stone wall
restored to its original material counts as stone again. No route crosses
a gap or consumes an offering for you.

## Repeatable River routes

Use Tiny seed `1963716225` and the earned [gear and boss itinerary](../app/src/androidTest/assets/nightfall-route.txt)
through the Star Keeper. The rows below give the solid support underfoot.
The character's position reads about 0.72 block higher.

| Oath | Furnace | Action | Oracle |
| --- | --- | --- | --- |
| Either | 318, 296 | Stay after claiming the Furnace | 318, 296 |
| Nullbloom | 317, 299 | Cut east and walk one block right | 318, 299 |
| Gilded Rot | 319, 298 | After the Furnace, mine 320, 297 and place a Lumen there. Cut west and walk left | 318, 298 |

The Nullbloom homecoming test pays for a seam garden and Echo, reclaims the
lamp by mining, makes the side trip and returns up column 317 to the repaired
home at 238, −20. It saves there and checks the reopened inventory, equipment,
home and ending. It runs with initial waits of 56, 131 and 231 ticks.

## What the evidence establishes

The earlier Android QA 42 journeys for both oaths used the **first row**.
Their `warning-5`, `seal-5`, `warning-10` and `seal-10` captures all use
x 318.5 and y 295.2765. Both resumed at the repaired home with the expected
claim mask (895 for Nullbloom and 959 for Gilded Rot). These were accelerated
gameplay commands on the active JNI session with touch save and reopen.
They did not exercise a side passage.

The [host walks](../engine/eidolith/tests/nightfall/oracle.rs) test the
second and third rows through ordinary Rust controls. They also check an
old session, a stale tap, rematch, lamp protection, blocked walls, exact
stone recovery and reopening on both sides of an edit. Run from the repo root
with `cargo test --locked --release --manifest-path engine/eidolith/Cargo.toml --test nightfall`.
[OracleChecks.kt](../tests/OracleChecks.kt) exercises HUD direction, cost,
threat priority and the five-quad chevron with fixed and moving phases.
These host checks alone do not establish Android touch or GPU behavior.

## Integration

River generation 4 reads two adjacent columns only on an eligible spent
Furnace landing. Rust checks each neighbouring station, stone support,
clearance and the total edit and pack cost. The existing idle WLD1 bearing
in word 13 points one step toward the preferred face. Open ground wins,
then the smaller cut, then east on a tie. Command 84 in slot 3 removes
only the selected wall. The Hollow Deeps command in slot 5 still widens
both sides. The player must walk to the ordinary Oracle station and spend
the normal offering. Camera coordinates during Sundering and duel phase
data retain their existing meanings. The save format, terrain algorithm
and history flags are unchanged.
