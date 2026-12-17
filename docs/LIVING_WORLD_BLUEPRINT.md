# Living World: region blueprint V1

This is a developer-only sampler, not a selectable world type. Opening a legacy save, starting a normal world and saving modifications still use the existing terrain and save paths.

V1 uses signed absolute coordinates, floor division for negative chunk addresses, two fixed integer elevation scales and a slower independent moisture field. Depth chunks are 32×32 and row-major, with silt, bedrock, warped glass shelves and compact Lumen pockets. The lattices do not depend on generation order or align with chunk boundaries. A sample does not keep neighboring chunks, advance time, create creatures, or load the full address range.

Run `gradle :core:checkRegionBlueprint` or the normal `:core:check`. Checks pin seed values and signatures, verify both axes across horizontal and vertical chunk seams, compare independently requested cells against complete chunk results, verify fresh/reversed generation, and reject invalid coordinate and version inputs.

Before any player-facing switch: isolate new generator identities from old saves, qualify real Tiny progression, define cache limits and measure Android traversal. The bounds here are validation limits, not shipped world-size options. Biome belts, resource availability, and corruption are not yet gameplay.
