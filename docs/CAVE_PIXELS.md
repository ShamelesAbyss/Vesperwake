# Real cave screenshot qualification

The recorded scene loads natural seed 0 with a CRC-valid staged player position in a roofed Lanternfen cave. Terrain edits and inventory are unchanged. The Android instrumentation checks the exact cells consumed by the Canvas light pass, then samples the actual composited screen PNG for bare upper band, bare lower band, and real-lit lower-band RGB at the same camera geometry. This is proof of a renderer path (after a pass), not a claim that the player walked there naturally or a physical-display benchmark.
