# One life across Nightfall

This regression follows one Hero from the native starting point through all nine destinations. It knows where to aim from the atlas. Each tick uses the normal movement, collision and discovery rules. No warp, stock grant or direct discovery edit is available. Mining and placing use the edit API, so the test measures reachability and save fidelity. Touch aiming, mining hold duration, rendering, human travel time and boss skill require separate checks.

## Replay

```sh
cargo test --manifest-path engine/eidolith/Cargo.toml --release --locked --offline --lib atlas::footpaths:: -- --include-ignored --nocapture --test-threads=1
```

Run both Tiny modes on every change. Opt into the longer six routes with the command above. The last route alone takes over 2.5 million simulation steps.

1. Find the nearest flint and cut down to First Light Below. Make the knife and mine the western wall for copper. Craft a pick and build back to the rim.
2. Travel to the nearer ocean. Cross the continent to the opposite shore and visit each surface marker along the way. A wet bank may require a cut step. Reclaim temporary steps when scaling a tall face to conserve stone and world edits.
3. Descend the seven galleries to Honey Saint. At each named destination require its current location code and discovery bit, encode a save, open it in a new session and compare its bytes, position, pack, pick and oath.
4. After the ninth arrival in each one-life world, apply lethal damage. Restore from disk-format bytes, reject ordinary revival and accept Surveyor succession. Reopen again and require all nine discoveries and the copper pick.

## Host results

Fourteen paths produced 126 verified arrival saves. Ten paths also exercised retirement and succession. Counts below include edits made and reclaimed while climbing. The last column counts edits still present before retirement.

| Size | Permanent Death | Seed | Ticks | Jumps | Mined | Placed | Retained edits |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Tiny | Off | 142 | 20234 | 167 | 173 | 84 | 125 |
| Tiny | On | 142 | 20234 | 167 | 173 | 84 | 129 |
| Tiny | Off | 12 | 14124 | 122 | 157 | 62 | 126 |
| Tiny | On | 12 | 14124 | 122 | 157 | 62 | 126 |
| Tiny | Off | -905 | 12596 | 122 | 136 | 45 | 123 |
| Tiny | On | -905 | 12596 | 122 | 136 | 45 | 127 |
| Tiny | Off | 8 | 18801 | 155 | 170 | 81 | 152 |
| Tiny | On | 8 | 18801 | 155 | 170 | 81 | 152 |
| Small | On | 142 | 28664 | 317 | 286 | 158 | 202 |
| Medium | On | 12 | 53148 | 434 | 428 | 228 | 319 |
| Large | On | -905 | 137757 | 1405 | 1044 | 811 | 789 |
| Vast | On | 8 | 240712 | 2088 | 1349 | 939 | 959 |
| Colossal | On | 1963716225 | 620374 | 6749 | 4082 | 3651 | 1776 |
| Titanic | On | 91 | 2508580 | 23464 | 12851 | 12134 | 4979 |
