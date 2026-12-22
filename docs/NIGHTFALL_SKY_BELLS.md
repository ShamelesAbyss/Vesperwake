# Wind Bells

Some wind belfries point to a second bell on a natural Aetherstone island. Look for the blue arrow by the pennant. The lower bell sends you straight up. The second bell gives you another lift into the high country.

## A first flight

Start **Tiny Overdrive seed 142**. Mine two moss blocks immediately west of spawn, then travel 13 columns east to the bell at −195. Stand in the middle and wait for the kite to clear the arch.

1. **Brace vane** spends one block on the socket to your left. Keep a second block for the high bell. A brace survives a save.
2. **Ride updraft** and let go of the move stick. Climb straight up past the shelf. When the direction changes to **Steer E 3**, move three columns east and release over the ring.
3. Land at −192 on row −47 in Thunderwreath. **Brace vane** again. The ring starts turning.
4. **Ride updraft** from the high bell. Steer away from rock. A ceiling can interrupt any gust. Mine the brace to recover your block. The bell stays quiet until you repair it.

Save on the upper shelf to return there. Active wind expires on a reload. The tower needs its stone supports. A cracked foundation stops the lift.

## Other routes

| Tiny seed | Lower column | Upper column and row | Destination |
| --- | --- | --- | --- |
| 364 | −216 | −219, −47 | Zephyr Isles |
| 716 | −289 | −291, −40 | Cloudgardens |
| 466 | −179 | −185, −90 | Cloudgardens |

On seed 466, **Catch updraft** a second time in the column above the lower bell before steering west. This 87-row climb exercises the midair transfer. The first ascent and every transfer still use the ordinary swept player movement.

## Scope and checks

A second tower is rare. A C4 ridge needs an open approach, three contiguous Aetherstone supports two to six columns away, headroom for its arch and room to drift across. Rust checks at most 86 rows the first time you approach and caches the result for this world. Later tile edits still control footing, socket occupancy and flight collision. Ordinary C4 belfries give a 50-tick gust. Earlier terrain versions keep the 17-tick gust.

The [host test](../engine/eidolith/tests/sky_bells.rs) covers all four journeys, both sockets, recovery of a paid block, a broken support, stale taps and reopening. TRL1 kind 1 words 20 to 23 carry the tower stage, target and gust duration. The same words retain their original use on other kinds of ruin. The two existing commands are 63 and 64. No save fields have been added.
