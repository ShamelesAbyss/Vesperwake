# Wet lamp fittings

An outdoor, player-installed Lumen lamp can pick up a thin, stationary green-gray
reflection along the lower lip of its fitting when its own terrain column is
raining. It is painted inside the already visible housing. It does not create
light, animate, expose buried ore, alter weather, or mark a target.

The worker only considers a small bounded subset of the currently visible ore
index, and only entries that are actually installed Lumen. The weather check
is local to each lamp, not the player. The sampler must confirm uninterrupted
air up to the world’s editable sky boundary, including tiles outside the
camera. Covered lamps, natural crystals, exhausted evidence budgets, and
uncertain exposure stay dry. The worker caches evidence until the terrain,
visible raster, or weather episode changes. No save fields change.

The sampler can examine at most 12 candidates using a shared ceiling of 448
sky probes, and accepts at most four accents. Critical and reduced display
tiers, and fittings smaller than 28 screen pixels, omit the extra draw.
The original dry fitting and tiny glyph fallback remain the same.

The host checks distinguish local rain from another column’s weather, open sky
from a real roof, and installed fittings from natural Lumen. The native
offscreen Canvas fixture checks that the mark’s changed pixels remain inside the
housing, do not animate, and are omitted below the size threshold. Source
compilation is not native execution, performance proof, or a gameplay capture.
