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
terrainSprites?.draw(
    c, p.cells, p.area.cols, p.area.rows, p.left, p.top,
    mx + (p.left - cx).toFloat() * u,
    my + (p.top - cy).toFloat() * u, u,
    worldKey = 0L // per-Field owner; change this when reusing for a different world/reload
)
```

A painter created for one `Field` can keep `worldKey=0L`. If the view/painter is reused across slots or restored worlds, pass a monotonically changing render generation, or call `clear()` before rendering the replacement. No terrain epoch is required: an exact 64-sprite descriptor comparison catches every changed tile, adjacent-chunk connection, exposure change and partial viewport boundary. Descriptors are not hashes.

Keep the background/cave-strata pass before terrain. Then keep air-cell cave darkness, light/intensity overlays and foreground visibility masks; then weather, exposed illuminated ore glints, landmarks, actors, encounter effects and HUD in their existing order. Lighting must never be baked into static chunks.

**No hidden-ore reveal:** `PrismaAtlas.renderMaterial` renders LUMEN as STONE when the supplied raster has no cardinal adjacent AIR. Both its visual variation and all neighboring tile connection masks use that stone identity. Unknown cells outside the viewport are not air. The authoritative `p.cells` and save IDs remain unchanged. Parent ore-glint gating can use:

```kotlin
val exposed = PrismaAtlas.hasAirNeighbor(
    p.cells, p.area.cols, p.area.rows, i % p.area.cols, i / p.area.cols
)
// draw a LUMEN glint only when exposed AND the existing illumination permits it
```

Exposure is conservative and snapshot-only. The atlas does not decide the illumination threshold; the later parent lighting/occlusion pass must still conceal unlit or opaque terrain. No world, generator, ore index or save is accessed by this painter.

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
| `prisma/surveyor_atlas.png` | 324 × 104 | Saltglass Surveyor: four idle, eight walk, two airborne and four mining frames, each 32 × 48 pixels |

The tiles combine moss crowns, root-bound earth, slate plates with mica seams, saltglass facets and basalt columns. The Surveyor has a pale glass hood, amber visor, split mauve field coat, sea-green lapel, copper fittings, rolled map, sample bottle, glowing enclosed lantern and articulated boots. Walking changes leg stride, coat tails and head/lantern bob; airborne frames change the leg pose; mining frames sweep a visible pick.

Every sprite has two extruded pixels on all edges and corners, including alpha. `PrismaAtlas` owns the named texture paths, integer source rectangles, actor anchor `(16,24)`, mask bits `N=1 E=2 S=4 W=8`, material rules and animation frame timing. `SpriteAtlas` decodes once as unscaled ARGB_8888, sets density to NONE and disables filtering, dithering and antialiasing. The actor width remains one world tile and height 1.5 tiles; no collision dimension changes.

Reproduce and check the committed pixels:

```sh
python3 tools/generate_prisma_atlas.py
python3 tools/generate_prisma_atlas.py --check
```

## Cache and lifetime invariants

`TerrainSpritePainter` aligns chunks to the world with signed floor division; each chunk is 8 × 8 tiles at 192 × 192 source pixels. The default cache holds at most 24 chunk bitmaps and at most 4 MiB of tracked bitmap allocation bytes. Nominal 24-chunk storage is 3,538,944 bytes. Decoded atlas storage is approximately 0.85 MiB. These bounds describe reachable renderer-owned cache storage, not an absolute process/GPU memory cap: Android may retain pending display-list bitmaps, and a cache miss uses a temporary bitmap.

The viewport dimensions must be actual integers in `1..128`, and `cells.size` must equal `cols*rows`. Only IDs `0..5` are accepted. Chunks never query missing tiles; out-of-viewport slots stay transparent. Screen chunk edges share one rounded lattice for gap-free fractional zoom. Changing zoom/camera changes destination rectangles, not source chunks. A changed tile is rebuilt before drawing; an all-air chunk removes its stale bitmap. No simulation object is mutated.

If the viewport contains more chunks than the cache can hold, only a bounded prefix is admitted on misses; the rest are drawn transiently. This avoids the cyclic all-miss behavior of streaming an oversized viewport through an LRU. Very large views still rebuild the non-admitted portion and cannot claim full warm-cache batching. `hits`, `misses`, `bitmapDraws`, `cachedChunks` and `cachedBytes` expose honest runtime counters.

All methods are single-owner UI/render-thread APIs, not synchronized concurrent APIs. At final view teardown, unbind `FieldArt`, close the terrain painter, then close the atlas. `clear()` is valid during a live painter's lifetime, while `close()` ends it. Stop callbacks before closing. Bitmaps are intentionally not explicitly recycled because Android's hardware Canvas may retain them in pending display lists. Cache eviction drops strong references and permits safe platform reclamation.

## Standalone checks and limits

`PrismaAtlasChecks.run()` is a new standalone object for the parent central check entrypoint; no existing check file or build configuration is modified here. Its `@JvmStatic main` is also runnable directly. It checks all source rectangle bounds and unique regions, all animation ranges, all 16 connections, negative coordinates, exact invalidation across a chunk boundary, fully enclosed ore equivalence, immutable snapshots, malformed inputs, LRU recency, byte/entry caps, oversized rejection, exact release callbacks and Long counter overflow.

The generator `--check` and the standalone core object were executed successfully with the parent-installed Kotlin 2.1.21 compiler. The three Android art sources plus core metadata also compile successfully against the parent's Android 15 stubs. Both PNGs were inspected visually. This verifies deterministic pixels, pure logic and source compilation, not an on-device frame-rate or screenshot qualification.

This is native Canvas caching, not a Vulkan/Unity renderer. Cold or changed chunks still require individual atlas draws into software bitmaps. The cache improves warm visible terrain but cannot promise a particular frame rate without on-device measurement. A small custom cache budget may reject a chunk; it is still drawn once and released normally. Parent integration owns lighting policy, runtime fallback selection and view lifecycle. No merges, commits, signing, workflows or releases are performed by this art work.
