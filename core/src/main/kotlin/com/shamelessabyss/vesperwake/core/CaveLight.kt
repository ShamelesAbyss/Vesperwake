package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

class LightField internal constructor(val left:Int,val top:Int,val width:Int,val height:Int,private val levels:ByteArray) {
    fun at(x:Int,y:Int):Int {
        val dx=x.toLong()-left; val dy=y.toLong()-top
        if(dx<0 || dy<0 || dx>=width || dy>=height) return 0
        return levels[dy.toInt()*width+dx.toInt()].toInt()
    }
}

/** Simulation-lane raster; the caller binds immutable row-major cells to this world, epoch, and geometry. */
class FrameTerrainRaster private constructor(private val world:Sandbox,private val epoch:Long,
                         private val left:Int,private val top:Int,
                         private val width:Int,private val height:Int,private val cells:IntArray,
                         private val rasterLeft:Int,private val rasterTop:Int,
                         private val rasterWidth:Int,private val rasterHeight:Int,
                         private val rasterCells:IntArray) {
    constructor(world:Sandbox,epoch:Long,left:Int,top:Int,width:Int,height:Int,cells:IntArray):
        this(world,epoch,left,top,width,height,cells,left,top,width,height,cells)
    init {
        require(width in 1..96 && height in 1..64 && cells.size==width*height)
        require(left>=Int.MIN_VALUE+CaveLight.LUMEN && left<=Int.MAX_VALUE-width-CaveLight.LUMEN)
        require(top>=Int.MIN_VALUE+CaveLight.LUMEN && top<=Int.MAX_VALUE-height-CaveLight.LUMEN)
        require(rasterWidth in width..width+2*CaveLight.LUMEN &&
            rasterHeight in height..height+2*CaveLight.LUMEN && rasterCells.size==rasterWidth*rasterHeight)
        require(epoch==world.terrainEpoch)
    }
    internal companion object {
        /** Takes ownership of the window's newly allocated padded data. */
        fun padded(world:Sandbox,left:Int,top:Int,width:Int,height:Int,pad:IntArray):FrameTerrainRaster {
            val halo=CaveLight.LUMEN
            require(width in 1..96 && height in 1..64)
            require(left>=Int.MIN_VALUE+halo && left<=Int.MAX_VALUE-width-halo)
            require(top>=Int.MIN_VALUE+halo && top<=Int.MAX_VALUE-height-halo)
            val stride=width+2*halo
            val paddedHeight=height+2*halo
            require(pad.size==stride*paddedHeight)
            val visible=IntArray(width*height)
            for(row in 0 until height) {
                val at=(row+halo)*stride+halo
                pad.copyInto(visible,row*width,at,at+width)
            }
            return FrameTerrainRaster(world,world.terrainEpoch,left,top,width,height,visible,
                left-halo,top-halo,stride,paddedHeight,pad)
        }
    }
    /** Borrowed read-only by contract; copy before modification. */
    fun visibleCells():IntArray=cells
    internal fun owner()=world
    internal fun epoch()=epoch
    internal fun left()=left
    internal fun top()=top
    internal fun visibleWidth()=width
    internal fun visibleHeight()=height
    internal fun rasterLeft()=rasterLeft
    internal fun rasterTop()=rasterTop
    internal fun rasterWidth()=rasterWidth
    internal fun rasterHeight()=rasterHeight
    internal fun rasterCells()=rasterCells
    internal fun matches(current:Sandbox,left:Int,top:Int,width:Int,height:Int):Boolean =
        current===world && epoch==current.terrainEpoch && left==this.left && top==this.top &&
            width==this.width && height==this.height
    internal fun tileAtOrElse(x:Int,y:Int,fallback:(Int,Int)->Tile):Tile {
        val dx=x-rasterLeft; val dy=y-rasterTop
        return if(dx in 0 until rasterWidth && dy in 0 until rasterHeight)
            Tile.entries[rasterCells[dy*rasterWidth+dx]]
            else fallback(x,y)
    }
}

/** World-lane cache for the visible raster plus CaveLight's bounded halo. */
class FrameTerrainWindow {
    private var previous:FrameTerrainRaster?=null

    fun sample(world:Sandbox,left:Int,top:Int,width:Int,height:Int):FrameTerrainRaster {
        require(width in 1..96 && height in 1..64)
        require(left>=Int.MIN_VALUE+CaveLight.LUMEN && left<=Int.MAX_VALUE-width-CaveLight.LUMEN)
        require(top>=Int.MIN_VALUE+CaveLight.LUMEN && top<=Int.MAX_VALUE-height-CaveLight.LUMEN)
        val padLeft=left-CaveLight.LUMEN; val padTop=top-CaveLight.LUMEN
        val padWidth=width+2*CaveLight.LUMEN; val padHeight=height+2*CaveLight.LUMEN
        val old=previous
        val sameGeometry=old!=null && old.visibleWidth()==width && old.visibleHeight()==height
        if(old!=null && world===old.owner() && sameGeometry && old.left()==left && old.top()==top &&
            old.epoch()==world.terrainEpoch) return old

        val cells=IntArray(padWidth*padHeight)
        val canOverlap=old!=null && world===old.owner() && sameGeometry &&
            absDifference(padLeft,old.rasterLeft())<padWidth && absDifference(padTop,old.rasterTop())<padHeight
        val change=if(old!=null && world===old.owner() && old.epoch()!=world.terrainEpoch &&
            old.epoch()!=Long.MAX_VALUE && world.terrainEpoch==old.epoch()+1L)
            world.terrainChangeSince(old.epoch()) else null
        val incremental=canOverlap && (old!!.epoch()==world.terrainEpoch || change!=null)
        var copyX0=0; var copyY0=0; var copyWidth=0; var copyHeight=0
        if(incremental) {
            val srcLeft=old!!.rasterLeft(); val srcTop=old.rasterTop()
            val overlapLeft=maxOf(padLeft,srcLeft); val overlapTop=maxOf(padTop,srcTop)
            val overlapRight=minOf(padLeft+padWidth,srcLeft+old.rasterWidth())
            val overlapBottom=minOf(padTop+padHeight,srcTop+old.rasterHeight())
            copyX0=overlapLeft-padLeft; copyY0=overlapTop-padTop
            copyWidth=overlapRight-overlapLeft; copyHeight=overlapBottom-overlapTop
            val oldCells=old.rasterCells()
            for(row in 0 until copyHeight) {
                val source=(overlapTop-srcTop+row)*old.rasterWidth()+(overlapLeft-srcLeft)
                val destination=(copyY0+row)*padWidth+copyX0
                oldCells.copyInto(cells,destination,source,source+copyWidth)
            }
            if(change!=null) for(i in 0 until change.cellCount) {
                val x=change.cellX(i); val y=change.cellY(i)
                val dx=x-padLeft; val dy=y-padTop
                if(dx in copyX0 until copyX0+copyWidth && dy in copyY0 until copyY0+copyHeight)
                    cells[dy*padWidth+dx]=world.tile(x,y).ordinal
            }
            // Only newly exposed rectangles are sampled; each call computes datum once per column.
            if(copyY0>0) world.fillTileOrdinals(padLeft,padTop,padWidth,copyY0,cells,0,padWidth)
            val lower=copyY0+copyHeight
            if(lower<padHeight) world.fillTileOrdinals(padLeft,padTop+lower,padWidth,padHeight-lower,
                cells,lower*padWidth,padWidth)
            if(copyHeight>0 && copyX0>0) world.fillTileOrdinals(padLeft,padTop+copyY0,copyX0,copyHeight,
                cells,copyY0*padWidth,padWidth)
            val right=copyX0+copyWidth
            if(copyHeight>0 && right<padWidth) world.fillTileOrdinals(padLeft+right,padTop+copyY0,
                padWidth-right,copyHeight,cells,copyY0*padWidth+right,padWidth)
        } else {
            world.fillTileOrdinals(padLeft,padTop,padWidth,padHeight,cells)
        }

        return FrameTerrainRaster.padded(world,left,top,width,height,cells).also { previous=it }
    }

    fun clear() { previous=null }
    private fun absDifference(a:Int,b:Int)=kotlin.math.abs(a.toLong()-b.toLong())
}

object CaveLight {
    const val LUMEN=8
    const val PLAYER=4
    const val WISP=6
    fun sample(world:Sandbox,left:Int,top:Int,width:Int,height:Int,placedOnly:Boolean=false,
               emitters:List<WispEmitter> = emptyList()):LightField =
        sampleInternal(left,top,width,height,floor(world.x).toInt(),floor(world.y).toInt(),
            if(placedOnly) world::isPlacedLumen else { _,_ -> true },emitters,world::tile)
    internal fun sampleRaster(current:Sandbox,left:Int,top:Int,width:Int,height:Int,
                              raster:FrameTerrainRaster,placedOnly:Boolean,emitters:List<WispEmitter>,
                              haloTile:(Int,Int)->Tile=current::tile):LightField {
        require(raster.matches(current,left,top,width,height))
        return sampleInternal(left,top,width,height,floor(current.x).toInt(),floor(current.y).toInt(),
            if(placedOnly) current::isPlacedLumen else { _,_ -> true },emitters) { x,y ->
            raster.tileAtOrElse(x,y,haloTile)
        }
    }
    internal fun sampleTiles(left:Int,top:Int,width:Int,height:Int,playerX:Int,playerY:Int,tile:(Int,Int)->Tile):LightField =
        sampleTiles(left,top,width,height,playerX,playerY,{_,_->true},tile)
    internal fun sampleTiles(left:Int,top:Int,width:Int,height:Int,playerX:Int,playerY:Int,emits:(Int,Int)->Boolean,tile:(Int,Int)->Tile):LightField =
        sampleInternal(left,top,width,height,playerX,playerY,emits,emptyList(),tile)
    private fun sampleInternal(left:Int,top:Int,width:Int,height:Int,playerX:Int,playerY:Int,emits:(Int,Int)->Boolean,
                               emitters:List<WispEmitter>,tile:(Int,Int)->Tile):LightField {
        require(emitters.size<=LumenWisps.MAX_ACTIVE)
        require(width in 1..96 && height in 1..64)
        require(left>=Int.MIN_VALUE+LUMEN && left<=Int.MAX_VALUE-width-LUMEN)
        require(top>=Int.MIN_VALUE+LUMEN && top<=Int.MAX_VALUE-height-LUMEN)
        val w=width+2*LUMEN; val h=height+2*LUMEN
        val light=ByteArray(w*h); val air=BooleanArray(w*h)
        val frontier=IntArray(w*h)
        var head=0; var tail=0
        var lantern=-1
        for(r in 0 until h) for(c in 0 until w) {
            val x=left-LUMEN+c; val y=top-LUMEN+r
            val t=tile(x,y); val i=r*w+c
            air[i]=t==Tile.AIR
            if(t==Tile.LUMEN && emits(x,y)) { light[i]=LUMEN.toByte(); frontier[tail++]=i }
            else if(air[i] && x==playerX && y==playerY) lantern=i
        }
        // Process each intensity frontier once. The player's smaller source joins at its own tier,
        // so an already brighter cell is never rescheduled and the queue needs at most w*h entries.
        for(level in LUMEN downTo 2) {
            if(level==WISP) for(wisp in emitters) {
                val c=wisp.x.toLong()-(left.toLong()-LUMEN)
                val r=wisp.y.toLong()-(top.toLong()-LUMEN)
                if(c in 0L until w.toLong() && r in 0L until h.toLong()) {
                    val i=r.toInt()*w+c.toInt()
                    if(air[i] && light[i]<WISP.toByte()) { light[i]=WISP.toByte(); frontier[tail++]=i }
                }
            }
            if(level==PLAYER && lantern>=0 && light[lantern]<PLAYER.toByte()) {
                light[lantern]=PLAYER.toByte(); frontier[tail++]=lantern
            }
            val end=tail
            val next=(level-1).toByte()
            while(head<end) {
                val i=frontier[head++]
                val r=i/w; val c=i%w
                if(c>0 && air[i-1] && light[i-1]==0.toByte()) { light[i-1]=next; frontier[tail++]=i-1 }
                if(c+1<w && air[i+1] && light[i+1]==0.toByte()) { light[i+1]=next; frontier[tail++]=i+1 }
                if(r>0 && air[i-w] && light[i-w]==0.toByte()) { light[i-w]=next; frontier[tail++]=i-w }
                if(r+1<h && air[i+w] && light[i+w]==0.toByte()) { light[i+w]=next; frontier[tail++]=i+w }
            }
        }
        val crop=ByteArray(width*height)
        for(row in 0 until height) {
            val start=(row+LUMEN)*w+LUMEN
            light.copyInto(crop,row*width,start,start+width)
        }
        return LightField(left,top,width,height,crop)
    }
}

/** Simulation-thread cache, with no allocation on a repeat view. The world owns invalidation. */
class CaveLightWindow(private val placedOnly:Boolean=false) {
    private var field: LightField? = null
    private var world: Sandbox? = null
    private var epoch = -1L
    private var playerX = 0
    private var playerY = 0
    private var first:WispEmitter?=null
    private var second:WispEmitter?=null

    fun sample(current: Sandbox, left: Int, top: Int, width: Int, height: Int,
               emitters:List<WispEmitter> = emptyList()): LightField =
        sampleFrame(current,left,top,width,height,null,emitters)

    fun sampleWithRaster(current:Sandbox,left:Int,top:Int,width:Int,height:Int,raster:FrameTerrainRaster,
                         emitters:List<WispEmitter> = emptyList()):LightField {
        require(raster.matches(current,left,top,width,height))
        return sampleFrame(current,left,top,width,height,raster,emitters)
    }

    private fun sampleFrame(current:Sandbox,left:Int,top:Int,width:Int,height:Int,
                            raster:FrameTerrainRaster?,emitters:List<WispEmitter>):LightField {
        require(emitters.size<=LumenWisps.MAX_ACTIVE)
        val e0=emitters.getOrNull(0)
        val e1=emitters.getOrNull(1)
        val x = floor(current.x).toInt()
        val y = floor(current.y).toInt()
        val cached = field
        if (current === world && epoch == current.terrainEpoch && x == playerX && y == playerY &&
            e0==first && e1==second && cached != null && cached.left == left && cached.top == top &&
            cached.width == width && cached.height == height) return cached
        val output = if(raster==null) CaveLight.sample(current,left,top,width,height,placedOnly,emitters)
            else CaveLight.sampleRaster(current,left,top,width,height,raster,placedOnly,emitters)
        world = current; epoch = current.terrainEpoch; playerX = x; playerY = y
        first=e0; second=e1
        field = output
        return output
    }
}

enum class Biome(val topColor:Int,val horizon:Int,val grain:Int,val rainThreshold:Int,val regrowTicks:Long) {
    LANTERNFEN(0xff130f28.toInt(),0xff694b6b.toInt(),0x648e7593,3,60),
    VITRIAL_STEPPE(0xff0c192d.toInt(),0xff416771.toInt(),0x657ab4bb,1,240);
    fun rainForRoll(roll:Int)=roll in 0 until rainThreshold
    fun isGrowthTick(tick:Long)=tick>0 && tick%regrowTicks==0L
}
object RegionClimate {
    fun at(x:Int)=when(Math.floorMod(Math.floorDiv(x,96)+1,4)) {
        0,1 -> Biome.LANTERNFEN
        else -> Biome.VITRIAL_STEPPE
    }
}
