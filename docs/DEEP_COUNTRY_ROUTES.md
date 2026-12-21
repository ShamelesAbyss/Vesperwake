# Deep Country • Two paths to Ascension

**Host-tested route.** Choose Continental, Tiny, seed **40101** on a fresh
Deep Country world (terrain revision 2). Use a separate new world for each
blight. The coordinates below are local tile columns and floor rows. West
is negative and depth increases downward. The sky entries use approximate
player height during lift.

**Device status.** This route passed with Rust gameplay inputs. Android
touch, HUD legibility, audio, the save menu and cold process restart still
need a device replay. The test reopens native save bytes after every claim.

## Pack for the climb

1. Walk west to column **−7**. Harvest moss at (−6, 8) and (−5, 8).
   Hold mine down column −7 from row 8 through 15. The first two cuts
   supply flint. Cut the side tiles (−8, 13), (−6, 13) and (−6, 14).
2. Craft the flint knife. Choose **Chime / Null** or **Chime / Rot**
   on Trail. The choice costs three stone and fixes the blight.
   Check for two moss, three earth, two stone and two Lumen.
3. Use Chime lift and steer west to the aqueduct. Keep this expedition
   separate from the river repair walkthrough, which spends other supplies.

## Follow the calls

At a site, choose **Call**, answer each warning with the named guard or
move out of the marked area, then **Strike** when the core opens. Stay
within three tiles of the original call with an unobstructed approach for
**Take relic**. Only a completed claim consumes the offering. A rematch
still costs supplies and cannot grant another victory bit.

| Encounter | Where to try | Claim cost | Field cue |
| --- | --- | --- | --- |
| Reed Regent | −12, 8 | 1 stone | Deflect Snare, Ground Thorns |
| Unstruck Bell | −12, 97 | 1 stone | Cut down the shaft. Wait for loose ground to settle, then Cut alcove. Chain safe hits through Silence |
| Saint of Wax, Rot only | −32, 3 | 1 stone, 1 earth, 1 moss | Stand on moss during Spores |
| Pearl Widow | −382, 30 | 1 stone, 1 moss | Deflect the western undertow. Keep the Tide Silk |
| Hollow Choir, Null only | −32, 3 | 2 stone | Leave the seam unlit to summon. Watch the shifting fracture edge |
| Tempest Scribe | 235, near −15 | 1 stone, 1 Lumen | Lift into Thunderwreath. Lightning can return to the previous mark |
| Last Sounding | 376, 29 | 1 stone, 1 earth, 1 Lumen | Tide Silk protects against Undertow. Guard Silence |
| Star Keeper | 376, near −79 | 2 stone, 1 Lumen | Climb again into the Astral Frontier after the sixth seal |
| Walking Furnace | 330, 311 | 1 stone, 2 earth | Descend below the eastern slope. Earth cushions Quake |
| Oracle of Ash | 330, 311 | 1 stone, 2 Lumen | Return to the Furnace site after its defeat. Leave the last ember mark before Meteor |

After the Bell, craft **Press Stone** twice and **Kindle Lumen** once.
The host replay then fights the Bell again to check that the tally stays
at two. Ride three Tongue lifts straight up the shaft. Steer west as soon
as the third clears the surface. On Rot, stop at the fracture before
the western sea. On Null, stop there on the way back. Lift at −32 to
clear the excavations on the eastward crossing. Jump or lift at steep steps.
Use held mining when a mineral stops Cut down.

The Last Sounding earns seal six on both routes. Combat advances to Hard.
The Keeper and Oracle require Ascension and do not advance the tally.
The Furnace adds the seventh qualifying victory. Each world can claim
nine of the ten named encounters because the two blights are exclusive.

## Reproduce on the host

```sh
cargo test --locked --manifest-path engine/eidolith/Cargo.toml --release --test deep_ascension -- --nocapture
```

The regression checks both orders, a repeated claim, saves before and
after committing, payment rejection, the age transition, the Oracle
prerequisite and field defenses. It starts at Medium. This run does
not establish reachability for other seeds, sizes or difficulty settings.
