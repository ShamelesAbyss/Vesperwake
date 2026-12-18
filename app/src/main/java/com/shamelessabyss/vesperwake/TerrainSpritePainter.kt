package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import com.shamelessabyss.vesperwake.core.BoundedAtlasCache
import com.shamelessabyss.vesperwake.core.EidolithOpaqueChunkWitness
import com.shamelessabyss.vesperwake.core.PrismaAtlas
import com.shamelessabyss.vesperwake.core.PrismaFrameAdmission
import com.shamelessabyss.vesperwake.core.PrismaVisibilityMask
import kotlin.math.roundToInt

/**
 * Owner-thread ready-cache lookup. It does not wait, enqueue or retain the
 * borrowed descriptor. Results are completed immutable GPU snapshots scoped
 * to the current surface, art and world, never a live swapchain image.
 */
internal fun interface EidolithReadyTerrainChunks {
    fun lookup(worldKey:Long,chunkKey:Long,descriptor:IntArray):Bitmap?
    /** All arrays and rectangles are synchronously borrowed, never retained by the renderer. */
    fun observedChunk(chunkKey:Long,ids:IntArray,destination:Rect,clip:Rect,native:Boolean) {}
}

/**
 * Single UI/render-thread owner. Caches static terrain only; illumination, rain,
 * ore pulses, landmarks, actors and HUD MUST remain later independent passes.
 * Only the supplied actual integer viewport can become pixels. No world queries.
 */
internal class TerrainSpritePainter(private val atlas:SpriteAtlas,
    cacheEntries:Int=PrismaAtlas.DEFAULT_CACHE_ENTRIES,cacheBytes:Long=PrismaAtlas.DEFAULT_CACHE_BYTES,
    private val maxBitmapBuildsPerFrame:Int=PrismaAtlas.DEFAULT_BITMAP_BUILDS_PER_FRAME,
    private val gpuChunks:EidolithReadyTerrainChunks?=null):AutoCloseable {
    private data class Chunk(val bitmap:Bitmap,val descriptor:IntArray)
    private val finish=EidolithTerrainFinish(atlas)
    private val chunks=BoundedAtlasCache<Long,Chunk>(cacheEntries,cacheBytes)
    private val scratch=IntArray(PrismaAtlas.CHUNK_TILES*PrismaAtlas.CHUNK_TILES)
    private val paint=Paint().apply { isAntiAlias=false; isFilterBitmap=false; isDither=false }
    private val source=Rect(0,0,PrismaAtlas.CHUNK_PIXELS,PrismaAtlas.CHUNK_PIXELS)
    private val destination=Rect()
    // No allocation in normal Canvas-only builds. Captures the hardware Canvas's
    // actual visible clip after the raster clip, not the padded worker viewport.
    private val gpuVisibleClip=if(gpuChunks!=null) Rect() else null
    private var trialClip:Rect?=null
    var trialDrawableChunks=0; private set
    var trialExactVulkanChunks=0; private set
    var trialCanvasChunks=0; private set
    private var world:Long?=null
    private var closed=false
    init { require(maxBitmapBuildsPerFrame>=0) }
    var hits:Long=0; private set
    var misses:Long=0; private set
    var totalBitmapBuilds:Long=0; private set
    var bitmapDraws:Int=0; private set
    var gpuChunkDraws:Int=0; private set
    var visibleGpuChunkDraws:Int=0; private set
    var bitmapBuilds:Int=0; private set
    var frameCacheHits:Int=0; private set
    var frameCacheMisses:Int=0; private set
    var directChunkDraws:Int=0; private set
    var directTileDraws:Int=0; private set
    val cachedChunks:Int get()=chunks.size
    val cachedBytes:Long get()=chunks.bytes

    /**
     * originX/Y is screen position of viewport tile (left,top), NOT world zero.
     * cols/rows are actual raster dimensions, cells.size == cols*rows; unit is
     * destination tile pitch. worldKey changes on world/slot reload, not each tick.
     * Exact descriptors include four in-viewport neighbors, visibility and coverage.
     * Gameplay supplies immutable actual-light visibility; null keeps legacy exposure-only behavior.
     */
    fun draw(c:Canvas,cells:IntArray,cols:Int,rows:Int,left:Int,top:Int,
        originX:Float,originY:Float,unit:Float,worldKey:Long=0L,
        visibility:PrismaVisibilityMask?=null,trackVisible:Boolean=false) {
        check(!closed)
        require(cols in 1..128 && rows in 1..128 && cells.size==cols*rows)
        require(visibility==null || visibility.size==cells.size)
        require(unit.isFinite() && unit>0f && originX.isFinite() && originY.isFinite())
        require(left.toLong()+cols-1<=Int.MAX_VALUE && top.toLong()+rows-1<=Int.MAX_VALUE)
        if(world!=worldKey) { chunks.clear(); world=worldKey }
        bitmapDraws=0; gpuChunkDraws=0; visibleGpuChunkDraws=0; bitmapBuilds=0; frameCacheHits=0; frameCacheMisses=0
        directChunkDraws=0; directTileDraws=0
        trialDrawableChunks=0; trialExactVulkanChunks=0; trialCanvasChunks=0
        val firstX=Math.floorDiv(left,PrismaAtlas.CHUNK_TILES)
        val firstY=Math.floorDiv(top,PrismaAtlas.CHUNK_TILES)
        val lastX=Math.floorDiv(left+cols-1,PrismaAtlas.CHUNK_TILES)
        val lastY=Math.floorDiv(top+rows-1,PrismaAtlas.CHUNK_TILES)
        val viewportKeys=ArrayList<Long>()
        for(cy in firstY..lastY) for(cx in firstX..lastX) {
            if(PrismaAtlas.chunkHasTerrain(cells,cols,rows,left,top,cx,cy)) viewportKeys.add(chunkKey(cx,cy))
        }
        val residents=chunks.keysSnapshot()
        val admission=PrismaFrameAdmission(viewportKeys,residents,chunks.maxEntries,chunks.maxBytes,maxBitmapBuildsPerFrame)
        // Pin visible residents before newcomers. Evict only outside the selected set,
        // not a warm resident that happens to occur later in this viewport's scan.
        for(key in residents) if(!admission.admits(key)) chunks.remove(key)
        val readySource=gpuChunks?.takeIf { c.isHardwareAccelerated }
        val save=c.save()
        try {
            // All chunk/tile edges share one rounded screen lattice at fractional zoom.
            c.clipRect(originX.roundToInt(),originY.roundToInt(),
                (originX+cols*unit).roundToInt(),(originY+rows*unit).roundToInt())
            val visibleClip=gpuVisibleClip?.takeIf { readySource!=null && c.getClipBounds(it) }
            val ownerClip=if(trackVisible) (trialClip ?: Rect().also { trialClip=it })
                .takeIf { c.getClipBounds(it) } else null
            for(cy in firstY..lastY) for(cx in firstX..lastX) {
                PrismaAtlas.chunkDescriptor(cells,cols,rows,left,top,cx,cy,scratch,visibility)
                val key=chunkKey(cx,cy)
                val x=(cx.toLong()*PrismaAtlas.CHUNK_TILES-left).toFloat()
                val y=(cy.toLong()*PrismaAtlas.CHUNK_TILES-top).toFloat()
                // Failed or stale admission is a Canvas miss, before any pixel is drawn.
                // Reuse the *current* rounded rectangle under a moving camera.
                val ready=readySource?.lookup(worldKey,key,scratch)
                if(ready!=null && ready.config==Bitmap.Config.HARDWARE && !ready.isRecycled &&
                    ready.width==PrismaAtlas.CHUNK_PIXELS && ready.height==PrismaAtlas.CHUNK_PIXELS) {
                    setDestination(originX,originY,x,y,unit)
                    c.drawBitmap(ready,source,destination,paint)
                    gpuChunkDraws++
                    if(ownerClip!=null) recordBitmapCoverage(ownerClip,true)
                    if(visibleClip!=null && isOpaqueInterior(visibleClip)) {
                        visibleGpuChunkDraws++
                        readySource.observedChunk(key,scratch,destination,visibleClip,true)
                    }
                    continue
                }
                var chunk=chunks[key]
                val warm=chunk!=null && chunk.descriptor.contentEquals(scratch)
                if(warm) {
                    hits++; frameCacheHits++
                } else {
                    misses++; frameCacheMisses++
                    chunks.remove(key)
                    chunk=null
                    // Omit empty chunks; a mined-away bitmap must not survive.
                    if(scratch.all { it<0 }) continue
                    if(admission.tryBuild(key)) {
                        val bitmap=Bitmap.createBitmap(PrismaAtlas.CHUNK_PIXELS,PrismaAtlas.CHUNK_PIXELS,Bitmap.Config.ARGB_8888)
                        bitmapBuilds++; totalBitmapBuilds++
                        bitmap.density=Bitmap.DENSITY_NONE
                        val target=Canvas(bitmap)
                        for(i in scratch.indices) {
                            val id=scratch[i]
                            if(id<0) continue
                            val x=(i%PrismaAtlas.CHUNK_TILES*PrismaAtlas.TILE_PIXELS).toFloat()
                            val y=(i/PrismaAtlas.CHUNK_TILES*PrismaAtlas.TILE_PIXELS).toFloat()
                            finish.draw(target,id,x,y,x+PrismaAtlas.TILE_PIXELS,y+PrismaAtlas.TILE_PIXELS)
                        }
                        chunk=Chunk(bitmap,scratch.copyOf())
                        // Never evict a pinned visible chunk if platform allocation exceeds
                        // the nominal weight. This bounded build may draw once without residency.
                        val weight=bitmap.allocationByteCount.toLong()
                        if(chunks.size<chunks.maxEntries && weight<=chunks.maxBytes-chunks.bytes)
                            chunks.put(key,chunk,weight)
                    }
                }
                if(chunk==null) {
                    val directVisible=ownerClip!=null && hasVisibleDirectTile(ownerClip,originX,originY,x,y,unit)
                    // Overflow or exhausted build budget: no temporary chunk bitmap.
                    directChunkDraws++
                    for(i in scratch.indices) {
                        val id=scratch[i]
                        if(id<0) continue
                        val tx=x+i%PrismaAtlas.CHUNK_TILES
                        val ty=y+i/PrismaAtlas.CHUNK_TILES
                        finish.draw(c,id,(originX+tx*unit).roundToInt().toFloat(),
                            (originY+ty*unit).roundToInt().toFloat(),
                            (originX+(tx+1)*unit).roundToInt().toFloat(),
                            (originY+(ty+1)*unit).roundToInt().toFloat())
                        directTileDraws++
                    }
                    if(directVisible) { trialDrawableChunks++; trialCanvasChunks++ }
                } else {
                    setDestination(originX,originY,x,y,unit)
                    c.drawBitmap(chunk.bitmap,source,destination,paint)
                    bitmapDraws++
                    if(ownerClip!=null) recordBitmapCoverage(ownerClip,false)
                    if(warm && visibleClip!=null && isOpaqueInterior(visibleClip))
                        readySource?.observedChunk(key,scratch,destination,visibleClip,false)
                }
            }
        } finally { c.restoreToCount(save) }
    }
    private fun isOpaqueInterior(clip:Rect)=EidolithOpaqueChunkWitness.visibleOpaqueInterior(scratch,
        destination.left,destination.top,destination.right,destination.bottom,
        clip.left,clip.top,clip.right,clip.bottom)
    // Bitmap sampling uses rounded chunk edges, not independently rounded direct-tile edges.
    // Never call a clipped edge "exact". If its destination intersects but opacity
    // is not proven, leave required > proven; the report records an UNKNOWN frame.
    private fun recordBitmapCoverage(clip:Rect,gpu:Boolean) {
        if(!Rect.intersects(clip,destination) || scratch.none { it>=0 }) return
        trialDrawableChunks++
        if(!isOpaqueInterior(clip)) return
        if(gpu) trialExactVulkanChunks++ else trialCanvasChunks++
    }

    private fun hasVisibleDirectTile(clip:Rect,ox:Float,oy:Float,x:Float,y:Float,u:Float):Boolean {
        setDestination(ox,oy,x,y,u)
        if(!Rect.intersects(destination,clip)) return false
        for(i in scratch.indices) {
            if(scratch[i]<0) continue
            val tx=x+i%PrismaAtlas.CHUNK_TILES
            val ty=y+i/PrismaAtlas.CHUNK_TILES
            val l=(ox+tx*u).roundToInt()
            val t=(oy+ty*u).roundToInt()
            val r=(ox+(tx+1)*u).roundToInt()
            val b=(oy+(ty+1)*u).roundToInt()
            if(l<r && t<b && l<clip.right && clip.left<r && t<clip.bottom && clip.top<b) return true
        }
        return false
    }

    private fun setDestination(originX:Float,originY:Float,x:Float,y:Float,unit:Float) {
        destination.set((originX+x*unit).roundToInt(),(originY+y*unit).roundToInt(),
            (originX+(x+PrismaAtlas.CHUNK_TILES)*unit).roundToInt(),
            (originY+(y+PrismaAtlas.CHUNK_TILES)*unit).roundToInt())
    }
    private fun chunkKey(x:Int,y:Int):Long=(x.toLong() shl 32) xor (y.toLong() and 0xffffffffL)
    /** Full invalidation for teardown/art changes; edit invalidation is automatic. */
    fun clear() { chunks.clear(); world=null }
    override fun close() { clear(); finish.close(); closed=true }
}
