# First Light Below · seed 6 starter route

Exact host source revision: `629e0af6165eb0f860a3941cdf5f8fb0da881d75`.

1. **Walk** one tile right on natural ground. The recorded simulation uses nine full rightward ticks from x −2.5 to −1.51; stand over terrain column −2.
2. **Aim down and mine.** Clear Moss at row 8, then four Earth at rows 9–12. Hold Use and keep the ray pointed downward; every test tick rechecks that the real ToolRay first hits the expected block.
3. **Press and equip.** Press Stone quantity 2 costs four Earth. Craft Mossbound Pick using the one Moss and both Stone. The real tool projection records it as equipped; no synthetic equip event, because the game automatically uses an owned pick.
4. **Descend.** Mine five Stone at rows 13–17, then natural Lumen at row 18. The pick reduced work to seven ticks per Stone and ten for the ore. The player moves down through the hole via normal fixed gravity, not teleportation.
5. **Raise your light.** Aim straight up at full range and place the one earned Lumen in the ToolRay-selected AIR tile (−2,12). Installed provenance and actual light emissions are checked; the encode/decode round trip retains lamp and equipped pick byte-for-byte.

The route uses 75 simulation ticks, not a claim about a player's completion time. No terrain edits/grants, save staging, privileged mining helper, or teleportation before the recorded actions. Host core only: this does not qualify Android inputs, dialogs, visuals, live enemy interruptions, or a way back out of the shaft. It intentionally ends at the first installed lamp.

Reproduce the route and independent seed-8 guide lifecycle with
`gradle :core:checkSandbox`. The Field Pack emulator job also includes the
`firstFieldShift` Android scenario for real hotbar selection, journal
navigation, and the pause/resume boundary. The Android test is separate
from the host route and must pass on an actual emulator before claiming
Android validation of the new Journal entry.
