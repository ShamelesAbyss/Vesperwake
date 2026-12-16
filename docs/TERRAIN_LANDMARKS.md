# Terrain landmarks

Survey at close range to read a terrain-backed landmark. There are no travel or combat rewards and no permanent quest flags.

- **Lantern Perch (Lanternfen):** a supported trail camp, a player-placed lumen block over its stone side, and free space above the moss side. Mining the lamp breaks the pattern.
- **Chime Arch (Vitrial Steppe):** a naturally generated lumen block between stone shoulders above a contiguous, three-tile-wide and two-tile-high passage. An installed lamp cannot mimic a natural seam.

The nearest query visits at most 145 cells within Manhattan distance eight of the player; refresh follows tile changes and is rate-limited when only the player moves. The Canvas overlay reads the same snapshot shown in the Survey text. Existing save bytes are sufficient to derive both landmarks. The seed 1 arch and supplied seed 4 camp fixture are checked by the core suite. Android functional CI does not by itself demonstrate a natural expedition to these landmarks.
