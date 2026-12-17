# PRISMA native Canvas art

PRISMA adds original, reproducible pixel art to the authoritative Android Kotlin game. It does not use Unity, Terraria images, external asset packs, a native GPU terrain mesh, or a different simulation. Canvas may be hardware accelerated by Android, but this implementation is honestly a source-resolution bitmap atlas and CPU-built chunk bitmap cache, not GPU mesh batching.

## Parent integration

Create one atlas and painter per `Field`/render owner, on the UI thread. Existing signatures remain available when art loading fails:

```kotlin
private val prismaAtlas = runCatching { SpriteAtlas(context.assets) }.getOrNull()
private val terrainSprites = prismaAtlas?.let { TerrainSpritePainter(it) }
private val artwork = FieldArt(prismaAtlas)
```

The actual viewport raster is the only terrain source. The draw call replaces the old solid-color terrain/tileDetails pass; do not draw both. `originX/Y` is the screen position of `(p.left, p.top)`, not world zero or the camera:

```kotlin
// litCells is BooleanArray(p.cells.size), sampled from the actual LightField:
// true only where that field reports real illumination, not guessed exposure.
val prismaVisibility = PrismaVisibilityMask(litCells)
terrainSprites?.draw(
    c, p.cells, p.area.cols, p.area.rows, p.left, p.top,
    mx + (p.left - cx).toFloat() * u,
    my + (p.top - cy).toFloat() * u, u,
    worldKey = 0L, // per-Field owner; change this on a different world/reload
    visibility = prismaVisibility
)
```

A painter created for one `Field` can keep `worldKey=0L`. If the view/painter is reused across slots or restored worlds, pass a monotonically changing render generation, or call `clear()` before rendering the replacement. No terrain epoch is required: an exact 64-sprite descriptor comparison catches every changed tile, adjacent-chunk connection, exposure change and partial viewport boundary. Descriptors are not hashes.

Keep the background/cave-strata pass before terrain. Then keep air-cell cave darkness, light/intensity overlays and foreground visibility masks; then weather, exposed illuminated ore glints, landmarks, actors, encounter effects and HUD in their existing order. Lighting must never be baked into static chunks.

**No hidden-ore reveal:** `PrismaAtlas.renderMaterial` renders natural LUMEN as STONE unless the supplied raster has cardinal adjacent AIR **and** the actual-light visibility mask reports illumination at the ore cell or one of its cardinal AIR neighbors. Light on a neighboring solid or diagonal cell cannot reveal it. Both its visual variation and all neighboring tile connection masks use the stone identity, making exposed-but-unlit ore descriptors identical to STONE. Unknown cells outside the viewport are not air or light. The authoritative `p.cells` and save IDs remain unchanged. Parent ore-glint gating can use the same rule:

```kotlin
val visibleOre = PrismaAtlas.isOreVisible(
    p.cells, p.area.cols, p.area.rows, i % p.area.cols, i / p.area.cols,
    visibility = prismaVisibility
)
// draw a LUMEN glint only when visibleOre AND the existing glint policy permits it
```

`PrismaVisibilityMask(BooleanArray)` defensively copies flags and exposes no mutable backing storage. Its size must equal `cells.size`; indexing follows the actual integer viewport raster. `draw`, `renderMaterial`, `mask`, `chunkDescriptor` and `isOreVisible` append optional `visibility: PrismaVisibilityMask? = null`, preserving existing positional calls and exposure-only tests. **The actual game passes a non-null mask generated from its actual LightField**; null is compatibility behavior, not a safe production lighting policy. The parent owns the illumination threshold and creates one coherent mask per raster/light snapshot. Visibility changes invalidate exact descriptors, but no light gradients or animated illumination are baked into cached terrain. No world, generator, ore index or save is accessed by this painter.

Before the unchanged actor method, set animation from authoritative simulation ticks:

```kotlin
artwork.surveyorAnimation(p.clockTicks,
    moving = p.x != p.x0,
    airborne = /* parent's grounded/jumping state */ false,
    mining = /* parent's active swing/mining state */ false)
artwork.surveyor(c, actorX, actorY, u, playerFacesLeft)
```

`surveyorAnimation(clockTicks, moving, airborne, mining=false)` chooses mining, then airborne, then walk, then idle. The old `surveyor(Canvas, x, y, u, facingLeft)` and `tileDetails` signatures are unchanged, as are `stars` and `edgeHeight`. Without `surveyorAnimation`, frame zero is a static idle sprite, not a claimed animation. Without an atlas, the original vector actor is the explicit fallback. `bindSprites(null)` can detach the atlas before teardown.

## Artwork and texture registry

`tools/generate_prisma_atlas.py` is the original artwork source, using local seeded arithmetic and hand-designed pixel motifs. Python 3 and Pillow are the only generator dependencies. No network or runtime generation is needed.

| Asset | RGBA dimensions | Content |
| --- | --- | --- |
| `prisma/terrain_atlas.png` | 448 × 420 | Five existing material IDs, 16 cardinal connection masks and three location-stable variants: 240 tiles at 24 × 24 pixels |
| `prisma/surveyor_atlas.png` | 324 × 156 | Saltglass Surveyor: four idle, eight walk, two generic airborne, four mining, two rising, two falling and two one-shot landing frames, each 32 × 48 pixels |

The tiles combine moss crowns, root-bound earth, slate plates with mica seams, saltglass facets and basalt columns. The Surveyor has a pale glass hood, amber visor, split mauve field coat, sea-green lapel, copper fittings, rolled map, sample bottle, glowing enclosed lantern and articulated boots. Walking changes leg stride, coat tails and head/lantern bob; airborne frames change the leg pose; mining frames sweep a visible pick.

Every sprite has two extruded pixels on all edges and corners, including alpha. `PrismaAtlas` owns the named texture paths, integer source rectangles, actor anchor `(16,24)`, mask bits `N=1 E=2 S=4 W=8`, material rules and animation frame timing. `SpriteAtlas` decodes once as unscaled ARGB_8888, sets density to NONE and disables filtering, dithering and antialiasing. The actor width remains one world tile and height 1.5 tiles; no collision dimension changes.

Reproduce and check the committed pixels:

```sh
python3 tools/generate_prisma_atlas.py
python3 tools/generate_prisma_atlas.py --check
```

## Cache and lifetime invariants

`TerrainSpritePainter` aligns chunks to the world with signed floor division; each chunk is 8 × 8 tiles at 192 × 192 source pixels. The default cache holds at most 24 chunk bitmaps and at most 4 MiB of tracked bitmap allocation bytes. Nominal 24-chunk storage is 3,538,944 bytes. Decoded atlas storage is approximately 0.91 MiB. These bounds describe reachable renderer-owned cache storage, not an absolute process/GPU memory cap: Android may retain pending display-list bitmaps. At most **two** chunk bitmaps are created per `draw` invocation by default (294,912 nominal bytes), even on cold, edited or oversized views. The constructor's `maxBitmapBuildsPerFrame` permits a different explicit nonnegative cap; zero is atlas-only on misses.

The viewport dimensions must be actual integers in `1..128`, and `cells.size` must equal `cols*rows`. Only IDs `0..5` are accepted. Chunks never query missing tiles; out-of-viewport slots stay transparent. Screen chunk edges share one rounded lattice for gap-free fractional zoom. Changing zoom/camera changes destination rectangles, not source chunks. A changed tile uses a fresh descriptor and either a bounded rebuild or direct atlas drawing; an all-air chunk removes its stale bitmap. No simulation object is mutated.

`PrismaFrameAdmission` first selects every visible resident, then fills remaining admission capacity with scan-order newcomers. Non-selected residents are dropped before building, protecting warm chunks encountered later in the scan from LRU eviction during a wide pan. Capacity is bounded by both entry count and nominal chunk bytes. Admitted misses may build only within the frame cap; **all other nonempty misses draw directly from the already-decoded atlas**, creating no temporary chunk bitmap. Stale chunks are removed and never drawn even when a rebuild is deferred. A platform allocation larger than nominal is admitted only if it fits without evicting protected residents; at most the bounded newly built bitmap may then draw once without residency.

Warm all-solid wide views retain up to 24 resident chunks without rebuilding their overflow, and slow pans preserve the visible overlap. Direct fallback increases tile draw calls; it is not a claim of full warm-cache batching or constant frame time. Device evidence can record per-draw `bitmapBuilds` (default ≤ 2), `frameCacheHits`, `frameCacheMisses`, `bitmapDraws`, `directChunkDraws`, `directTileDraws`, `cachedChunks` and `cachedBytes`; `hits`, `misses` and `totalBitmapBuilds` are cumulative. A repeated unchanged warm wide viewport should report zero builds, resident hits, and direct overflow draws. Fast pans, edits and visibility transitions can use the bounded two builds and direct fallback.

All methods are single-owner UI/render-thread APIs, not synchronized concurrent APIs. At final view teardown, unbind `FieldArt`, close the terrain painter, then close the atlas. `clear()` is valid during a live painter's lifetime, while `close()` ends it. Stop callbacks before closing. Bitmaps are intentionally not explicitly recycled because Android's hardware Canvas may retain them in pending display lists. Cache eviction drops strong references and permits safe platform reclamation.

## Standalone checks and limits

`PrismaAtlasChecks.run()` is a standalone object for the parent central check entrypoint; no existing check file or build configuration is modified here. Its `@JvmStatic main` is also runnable directly. It checks all source rectangle bounds and unique regions, all animation ranges, all 16 connections, negative coordinates, exact invalidation across a chunk boundary, enclosed and exposed-unlit ore/STONE descriptor equivalence, immutable visibility, lit AIR/cell versus solid/diagonal gating, lighting invalidation, malformed inputs, zero/tiny budgets, bounded cold builds, stable repeated all-solid wide views and 80 simulated pan steps, LRU recency, byte/entry caps, oversized rejection, exact release callbacks and Long counter overflow.

Original asset qualification ran the generator `--check`, compiled the Android art sources against the parent's Android 15 stubs, and visually inspected both PNGs. This renderer review revision reran the expanded standalone core checks successfully with the cached Kotlin 2.1.21 compiler, without a concurrent Gradle build. Android integration and on-device wide-pan memory/frame-stat qualification remain parent-owned; pure simulation is not device evidence.

This is native Canvas caching, not a Vulkan/Unity renderer. Admitted cold or changed chunks still require individual atlas draws into software bitmaps within the build cap; all other misses use direct atlas draws. The cache improves warm visible terrain but cannot promise a particular frame rate without on-device measurement. Parent integration owns actual-LightField sampling, runtime fallback selection, device wide-pan memory/frame-stat qualification and view lifecycle. No merges, commits, signing, workflows or releases are performed by this art work.
