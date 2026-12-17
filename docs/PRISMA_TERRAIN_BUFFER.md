# PRISMA terrain buffer

`PrismaTerrainBuffer.prepare(cells: IntArray, oreAppearance: ByteArray): IntArray`
replaces the per-redraw terrain copy in `Field.renderWorldFrame`. The UI owns one
buffer instance. Its result is borrowed until the next `prepare` call: consume it
synchronously, never retain it or use it as authoritative input. The class is not
thread-safe.

## Masking and storage

Every call recomputes every output cell, even when the input arrays have the same
identity or were edited in place. Only `Tile.LUMEN.ordinal` with
`OreVisibility.HIDDEN` becomes `Tile.STONE.ordinal`. Natural and installed Lumen,
other tile IDs, and unknown appearance flags retain the former copy/mask behavior.
Neither authoritative input is modified.

Equal array lengths and a maximum of `128 * 128` cells are checked before retained
storage changes. Empty arrays are accepted. This API has no width/height arguments;
`TerrainSpritePainter` still validates each viewport axis in `1..128`. Output is
exact-sized on both growth and shrink. Only one output array is retained, with at
most 16,384 integers (65,536 payload bytes, excluding the array header). Same-size
calls return the same array and the successful steady-state loop allocates nothing.
Size changes allocate a replacement; callers must release previous borrows.

## Renderer boundary

`TerrainSpritePainter.draw` consumes the array synchronously. Its cached chunks
retain copies of its own chunk descriptors, not the supplied terrain array. This
makes UI-owned borrowed scratch safe without changing chunk admission, eviction,
or cold/warm bitmap build budgets. The actual-light visibility mask and later
visible-Lumen overlay are unchanged, as is the vector fallback.

## Checks and limits

`checkPrismaTerrainBuffer`, registered immediately after `checkRasterIndex` in
`SandboxChecks`, compares against the former copy/mask implementation. It crosses
every tile enum ID and sentinel IDs with all 256 byte flags, checks unchanged inputs,
reuses scratch across fresh arrays, and observes in-place input changes. Rejected
length mismatches and oversized inputs preserve the retained array and its contents.
Growth, shrink, empty, and maximum-size cases verify exact-sized reuse.

This change removes the full terrain-array allocation on same-size redraws. It does
not remove other frame allocations, cache descriptors, or bitmap allocations.
Source compilation and core checks do not establish device frame timing or FPS.
