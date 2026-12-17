# First Light Below · seed 6 starter route

Exact host source revision: `629e0af6165eb0f860a3941cdf5f8fb0da881d75`.

**Start this route:** Open **Survey → Manage → Worlds**, choose an **empty** expedition slot and tap **Choose field route · First Light Below**. This fills the editable **World seed** with **6**. Press **Create** to start, edit the seed for a different world, or press **Cancel** to leave without creating anything. This is the world seed prompt, not the experimental Survey Table. If another save occupies the slot before Create takes effect, the game keeps you in your current world. Matching seed numbers never prove a new save was created.

1. **Walk** one tile right on natural ground. The recorded simulation uses nine full rightward ticks from x −2.5 to −1.51; stand over terrain column −2.
2. **Aim down and mine.** Clear Moss at row 8, then four Earth at rows 9–12. Hold Use and keep the ray pointed downward; every test tick rechecks that the real ToolRay first hits the expected block.
3. **Press and equip.** Press Stone quantity 2 costs four Earth. Craft Mossbound Pick using the one Moss and both Stone. The real tool projection records it as equipped; no synthetic equip event, because the game automatically uses an owned pick.
4. **Descend.** Mine five Stone at rows 13–17, then natural Lumen at row 18. The pick reduced work to seven ticks per Stone and ten for the ore. The player moves down through the hole via normal fixed gravity, not teleportation.
5. **Raise your light.** Aim straight up at full range and place the one earned Lumen in the ToolRay-selected AIR tile (−2,12). Installed provenance and actual light emissions are checked; the encode/decode round trip retains lamp and equipped pick byte-for-byte.

## Return with the lamp in place

Validated against core checkpoint `00f746fae7049d8f7e4aca426ae2b11ab8f11d0f`, resuming from the actual encode/decode save at the end of the first descent.

1. **Build up four steps.** Let the player settle on row 19. Select Stone, jump, and aim directly down. Place only once the ray selects the cell above your current footing and your body has cleared it. Land on that block before repeating. Build in column −2 through rows 18, 17, 16, and 15. Leave the lamp at (−2,12) untouched.
2. **Cut around the lamp.** From the row-15 support, mine the adjacent Stone at (−1,14) and then (−1,13), in that order. Move one tile right into the opening; its untouched floor is row 15.
3. **Open and climb the return column.** Mine the Earth ceiling in column −1 from rows 12 through 9. Jump-and-place two more supports to reach floor row 13. Open the exit by mining the Moss at (−1,8), then use the same jump-and-place movement to build up through rows 12, 11, 10, 9, and 8. Use carried Stone until it is exhausted, then Earth earned from this cut.
4. **Step onto natural ground.** Move a tile right onto untouched Moss at (0,8). The placed lamp below remains where you left it. All 11 supports, the equipped Mossbound Pick, the surface position, and the installed-lamp flag survived a second byte-identical save round trip.

The first descent reached the lamp after 75 fixed ticks; the return reached natural footing at tick 1,122, including deliberately long settling checkpoints. Total scaffolding cost: 7 Stone and 4 Earth, all earned along this route. These are host test timings, not expected player completion or device performance. No grant, edited starting fixture, teleport, or privileged mining call. This specific route is verified for seed 6 only; it does not independently qualify Android build gestures, live enemy avoidance, or physical hardware.

Regression checked at `4c0d70f932f88e1c91a6a48b61b4db4e0a888108`: aiming alone and rejected placements (empty inventory or still standing in the proposed scaffold) leave save bytes unchanged. Aim only while passing the lamp: the ray hits it before a cell behind it, so don't press **Use** there. On the tested return footing the lamp remains installed, but no **Survey Line** appears from the surface. The separate **Survey beacon pulse** does report your installed lamp left and below, at mid range (seven Manhattan tiles from the surface cell). The pulse is proximity only: it is neither line of sight nor a path back to the lamp. Nearby exposed natural Lumen does not create this pulse.

Reproduce the route and independent seed-8 guide lifecycle with
`gradle :core:checkSandbox`. The Field Pack emulator job also includes the
`firstFieldShift` Android scenario for real hotbar selection, journal
navigation, and the pause/resume boundary. The Android test is separate
from the host route and must pass on an actual emulator before claiming
Android validation of the new Journal entry.


[Scaffold check](FIRST_LIGHT_SCAFFOLD.md) is an optional in-game Journal reading for one possible supported step. It does not solve the route for you.
