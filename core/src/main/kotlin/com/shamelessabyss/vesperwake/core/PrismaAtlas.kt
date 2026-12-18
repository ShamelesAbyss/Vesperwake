package com.shamelessabyss.vesperwake.core

/** Pixel coordinates exclude the two-pixel extruded gutter; no normalized/filtering UVs. */
data class PrismaSpriteRegion(val asset:String,val left:Int,val top:Int,val width:Int,val height:Int,
    val anchorX:Int=0,val anchorY:Int=0)

enum class SurveyorPose { IDLE, WALK, AIR, MINE, RISE, FALL, LAND }

/** Immutable render snapshot: true means actual LightField light at that raster cell. */
class PrismaVisibilityMask(litCells:BooleanArray) {
    private val lit=litCells.copyOf()
    val size:Int get()=lit.size
    fun isLit(index:Int):Boolean=lit[index]
}

/** Render-only registry: ordinal tile/save IDs are never remapped or serialized here. */
object PrismaAtlas {
    const val TILE_PIXELS=24
    const val PADDING=2
    const val TERRAIN_COLUMNS=16
    const val TERRAIN_COUNT=240
    const val TERRAIN_WIDTH=448
    const val TERRAIN_HEIGHT=420
    const val SURVEYOR_COLUMNS=9
    const val SURVEYOR_FRAME_WIDTH=32
    const val SURVEYOR_FRAME_HEIGHT=48
    const val LEGACY_SURVEYOR_COUNT=4+8+2+4
    const val RISE_OFFSET=LEGACY_SURVEYOR_COUNT
    const val FALL_OFFSET=RISE_OFFSET+2
    const val LAND_OFFSET=FALL_OFFSET+2
    const val SURVEYOR_COUNT=LAND_OFFSET+2
    const val SURVEYOR_WIDTH=SURVEYOR_COLUMNS*(SURVEYOR_FRAME_WIDTH+PADDING*2)
    const val SURVEYOR_HEIGHT=((SURVEYOR_COUNT+SURVEYOR_COLUMNS-1)/SURVEYOR_COLUMNS)*(SURVEYOR_FRAME_HEIGHT+PADDING*2)
    const val TERRAIN_ASSET="prisma/terrain_atlas.png"
    const val SURVEYOR_ASSET="prisma/surveyor_atlas.png"
    const val NORTH=1
    const val EAST=2
    const val SOUTH=4
    const val WEST=8
    const val CHUNK_TILES=8
    const val CHUNK_PIXELS=CHUNK_TILES*TILE_PIXELS
    const val CHUNK_BYTES=CHUNK_PIXELS*CHUNK_PIXELS*4L
    const val DEFAULT_CACHE_ENTRIES=24
    const val DEFAULT_CACHE_BYTES=4L*1024*1024
    const val DEFAULT_BITMAP_BUILDS_PER_FRAME=2

    fun terrainId(tile:Int,mask:Int,variant:Int):Int {
        require(tile in 1..5 && mask in 0..15 && variant in 0..2)
        return (tile-1)*48+mask*3+variant
    }
    fun terrain(id:Int):PrismaSpriteRegion {
        require(id in 0 until TERRAIN_COUNT)
        val stride=TILE_PIXELS+PADDING*2
        return PrismaSpriteRegion(TERRAIN_ASSET,id%TERRAIN_COLUMNS*stride+PADDING,
            id/TERRAIN_COLUMNS*stride+PADDING,TILE_PIXELS,TILE_PIXELS)
    }
    fun surveyor(id:Int):PrismaSpriteRegion {
        require(id in 0 until SURVEYOR_COUNT)
        return PrismaSpriteRegion(SURVEYOR_ASSET,id%SURVEYOR_COLUMNS*(SURVEYOR_FRAME_WIDTH+PADDING*2)+PADDING,
            id/SURVEYOR_COLUMNS*(SURVEYOR_FRAME_HEIGHT+PADDING*2)+PADDING,SURVEYOR_FRAME_WIDTH,SURVEYOR_FRAME_HEIGHT,16,24)
    }
    fun animationFrame(pose:SurveyorPose,ticks:Long):Int {
        val offset:Int; val count:Int; val duration:Int
        when(pose) {
            SurveyorPose.IDLE -> { offset=0; count=4; duration=12 }
            SurveyorPose.WALK -> { offset=4; count=8; duration=3 }
            SurveyorPose.AIR -> { offset=12; count=2; duration=6 }
            SurveyorPose.MINE -> { offset=14; count=4; duration=3 }
            SurveyorPose.RISE -> { offset=RISE_OFFSET; count=2; duration=6 }
            SurveyorPose.FALL -> { offset=FALL_OFFSET; count=2; duration=6 }
            SurveyorPose.LAND -> return LAND_OFFSET+(ticks.coerceIn(0L,5L)/3L).toInt()
        }
        return offset+Math.floorMod(Math.floorDiv(ticks,duration.toLong()),count.toLong()).toInt()
    }
    fun variant(worldX:Int,worldY:Int,tile:Int):Int {
        var h=worldX*0x1f123bb5 xor worldY*0x159a55e5 xor tile*0x511
        h=(h xor (h ushr 16))*0x45d9f3b
        return (h xor (h ushr 16)).ushr(1)%3
    }
    /** Moss/earth are one connected mass; other material boundaries retain their bevel. */
    fun connects(a:Int,b:Int):Boolean = a!=0 && (a==b || (a in 1..2 && b in 1..2))

    /** Unknown neighbors at the viewport cut are NOT air and never reveal an ore. */
    fun hasAirNeighbor(cells:IntArray,cols:Int,rows:Int,column:Int,row:Int):Boolean {
        require(cols in 1..128 && rows in 1..128 && cells.size==cols*rows)
        require(column in 0 until cols && row in 0 until rows)
        val at=row*cols+column
        return (row>0 && cells[at-cols]==0) || (column<cols-1 && cells[at+1]==0) ||
            (row<rows-1 && cells[at+cols]==0) || (column>0 && cells[at-1]==0)
    }
    /** Null preserves the historical exposure-only API; gameplay supplies actual light. */
    fun isOreVisible(cells:IntArray,cols:Int,rows:Int,column:Int,row:Int,
        visibility:PrismaVisibilityMask?=null):Boolean {
        require(visibility==null || visibility.size==cells.size)
        if(!hasAirNeighbor(cells,cols,rows,column,row)) return false
        if(visibility==null) return true
        val at=row*cols+column
        return visibility.isLit(at) ||
            (row>0 && cells[at-cols]==0 && visibility.isLit(at-cols)) ||
            (column<cols-1 && cells[at+1]==0 && visibility.isLit(at+1)) ||
            (row<rows-1 && cells[at+cols]==0 && visibility.isLit(at+cols)) ||
            (column>0 && cells[at-1]==0 && visibility.isLit(at-1))
    }
    /** Visual material only: saves and snapshot tile IDs remain untouched. */
    fun renderMaterial(cells:IntArray,cols:Int,rows:Int,column:Int,row:Int,
        visibility:PrismaVisibilityMask?=null):Int {
        require(cols in 1..128 && rows in 1..128 && cells.size==cols*rows)
        require(column in 0 until cols && row in 0 until rows)
        require(visibility==null || visibility.size==cells.size)
        val tile=cells[row*cols+column]
        return if(tile==4 && !isOreVisible(cells,cols,rows,column,row,visibility)) 3 else tile
    }

    /**
     * Only reads supplied raster, never a world/generator. Unknown neighbors connect to
     * avoid inventing exposure at a viewport cut. Caller owns a coherent immutable snapshot.
     */
    fun mask(cells:IntArray,cols:Int,rows:Int,column:Int,row:Int,
        visibility:PrismaVisibilityMask?=null):Int {
        require(cols in 1..128 && rows in 1..128 && cells.size==cols*rows)
        require(column in 0 until cols && row in 0 until rows)
        val tile=renderMaterial(cells,cols,rows,column,row,visibility)
        if(tile==0) return 0
        var mask=0
        if(row==0 || connects(tile,renderMaterial(cells,cols,rows,column,row-1,visibility))) mask=mask or NORTH
        if(column==cols-1 || connects(tile,renderMaterial(cells,cols,rows,column+1,row,visibility))) mask=mask or EAST
        if(row==rows-1 || connects(tile,renderMaterial(cells,cols,rows,column,row+1,visibility))) mask=mask or SOUTH
        if(column==0 || connects(tile,renderMaterial(cells,cols,rows,column-1,row,visibility))) mask=mask or WEST
        return mask
    }

    /** Render material substitutions never turn terrain into air. */
    fun chunkHasTerrain(cells:IntArray,cols:Int,rows:Int,left:Int,top:Int,chunkX:Int,chunkY:Int):Boolean {
        require(cols in 1..128 && rows in 1..128 && cells.size==cols*rows)
        val localX=chunkX.toLong()*CHUNK_TILES-left
        val localY=chunkY.toLong()*CHUNK_TILES-top
        val x0=maxOf(0L,localX)
        val y0=maxOf(0L,localY)
        val x1=minOf(cols.toLong(),localX+CHUNK_TILES)
        val y1=minOf(rows.toLong(),localY+CHUNK_TILES)
        if(x0>=x1 || y0>=y1) return false
        for(y in y0.toInt() until y1.toInt()) {
            val start=y*cols
            for(x in x0.toInt() until x1.toInt()) if(cells[start+x]!=Tile.AIR.ordinal) return true
        }
        return false
    }

    /** A 64-element exact descriptor; -1 is transparent/outside supplied viewport. */
    fun chunkDescriptor(cells:IntArray,cols:Int,rows:Int,left:Int,top:Int,chunkX:Int,chunkY:Int,out:IntArray,
        visibility:PrismaVisibilityMask?=null) {
        require(cols in 1..128 && rows in 1..128 && cells.size==cols*rows)
        require(visibility==null || visibility.size==cells.size)
        require(out.size==CHUNK_TILES*CHUNK_TILES)
        out.fill(-1)
        val x0=chunkX.toLong()*CHUNK_TILES; val y0=chunkY.toLong()*CHUNK_TILES
        for(y in 0 until CHUNK_TILES) for(x in 0 until CHUNK_TILES) {
            val col=x0+x-left; val row=y0+y-top
            if(col<0 || col>=cols || row<0 || row>=rows) continue
            val c=col.toInt(); val r=row.toInt(); val tile=cells[r*cols+c]
            require(tile in 0..5) { "Unsupported raster tile ID $tile" }
            val material=renderMaterial(cells,cols,rows,c,r,visibility)
            if(material!=0) out[y*CHUNK_TILES+x]=terrainId(material,mask(cells,cols,rows,c,r,visibility),variant((x0+x).toInt(),(y0+y).toInt(),material))
        }
    }
}

/**
 * One frame's pure admission/build policy. Protect every visible resident before
 * selecting newcomers, regardless of scan order; wide views cannot sweep the LRU.
 * The painter drops non-selected residents before building so selected ones stay pinned.
 */
class PrismaFrameAdmission(viewportKeys:List<Long>,residentKeys:Set<Long>,maxEntries:Int,maxBytes:Long,
    val maxBuilds:Int=PrismaAtlas.DEFAULT_BITMAP_BUILDS_PER_FRAME) {
    val capacity:Int
    private val admitted=LinkedHashSet<Long>()
    var builds:Int=0; private set
    init {
        require(maxEntries>0 && maxBytes>0 && maxBuilds>=0)
        capacity=minOf(maxEntries.toLong(),maxBytes/PrismaAtlas.CHUNK_BYTES).toInt()
        for(key in viewportKeys) if(key in residentKeys && admitted.size<capacity) admitted.add(key)
        for(key in viewportKeys) if(admitted.size<capacity) admitted.add(key)
    }
    internal fun restartFrame() { builds=0 }
    fun admits(key:Long):Boolean=key in admitted
    fun tryBuild(key:Long):Boolean {
        if(!admits(key) || builds>=maxBuilds) return false
        builds++
        return true
    }
}

/**
 * Single-owner render-thread LRU with explicit byte + entry bounds. Oversize inserts
 * return false without taking ownership. Values evicted/replaced are released once.
 * Android users should drop references, NOT recycle bitmaps in a pending display list.
 */
class BoundedAtlasCache<K:Any,V:Any>(val maxEntries:Int,val maxBytes:Long,
    private val release:(V)->Unit={}) {
    private data class Entry<V>(val value:V,val bytes:Long)
    private val values=LinkedHashMap<K,Entry<V>>(16,.75f,true)
    var bytes:Long=0; private set
    val size:Int get()=values.size
    fun keysSnapshot():Set<K> = values.keys.toSet()
    internal fun sameKeys(snapshot:Set<K>)=values.keys==snapshot
    init { require(maxEntries>0 && maxBytes>0) }
    operator fun get(key:K):V?=values[key]?.value
    fun put(key:K,value:V,weight:Long):Boolean {
        require(weight>0)
        if(weight>maxBytes) return false
        values.remove(key)?.let { bytes-=it.bytes; release(it.value) }
        // Subtract before addition so byte counters cannot overflow with Long budgets.
        while(values.isNotEmpty() && (values.size>=maxEntries || bytes>maxBytes-weight)) {
            val first=values.entries.iterator()
            val entry=first.next().value
            first.remove(); bytes-=entry.bytes; release(entry.value)
        }
        values[key]=Entry(value,weight); bytes+=weight
        return true
    }
    fun remove(key:K):Boolean {
        val entry=values.remove(key) ?: return false
        bytes-=entry.bytes; release(entry.value); return true
    }
    fun clear() {
        val old=values.values.toList()
        values.clear(); bytes=0
        old.forEach { release(it.value) }
    }
}


/** Single painter owner. Reuse selection only when both inputs match exactly.
 * Bitmap recency and contents do not affect membership. Builds are per redraw.
 */
class PrismaAdmissionFrames<V:Any>(private val chunks:BoundedAtlasCache<Long,V>,
                                   private val maxBuilds:Int) {
    private val order=LongArray(17*17)
    private val previous=LongArray(order.size)
    private var count=0
    private var previousCount=0
    private var changed=false
    private var residents=emptySet<Long>()
    private var policy:PrismaFrameAdmission?=null

    fun begin() { count=0; changed=false }

    fun include(key:Long) {
        require(count<order.size)
        if(previous[count]!=key) changed=true
        order[count++]=key
    }

    fun select():PrismaFrameAdmission {
        val prior=policy
        if(prior!=null && !changed && count==previousCount && chunks.sameKeys(residents)) {
            prior.restartFrame()
            return prior
        }
        residents=chunks.keysSnapshot()
        val next=PrismaFrameAdmission(List(count) { order[it] },residents,
            chunks.maxEntries,chunks.maxBytes,maxBuilds)
        for(key in residents) if(!next.admits(key)) chunks.remove(key)
        order.copyInto(previous,endIndex=count)
        previousCount=count
        // A pruned key could be reinserted before the next frame. Never
        // reuse a selection whose eviction work would need replaying.
        policy=next.takeIf { chunks.size==residents.size }
        return next
    }
}
