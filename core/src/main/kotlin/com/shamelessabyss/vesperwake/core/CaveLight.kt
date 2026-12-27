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
class FrameTerrainRaster(private val world:Sandbox,private val epoch:Long,
                         private val left:Int,private val top:Int,
                         private val width:Int,private val height:Int,private val cells:IntArray) {
    init {
        require(width in 1..96 && height in 1..64 && cells.size==width*height)
        require(left>=Int.MIN_VALUE+CaveLight.LUMEN && left<=Int.MAX_VALUE-width-CaveLight.LUMEN)
        require(top>=Int.MIN_VALUE+CaveLight.LUMEN && top<=Int.MAX_VALUE-height-CaveLight.LUMEN)
        require(epoch==world.terrainEpoch)
    }
    internal fun matches(current:Sandbox,left:Int,top:Int,width:Int,height:Int):Boolean =
        current===world && epoch==current.terrainEpoch && left==this.left && top==this.top &&
            width==this.width && height==this.height
    internal fun tileAtOrElse(x:Int,y:Int,fallback:(Int,Int)->Tile):Tile {
        val dx=x-left; val dy=y-top // Queried only in the checked padded rectangle.
        return if(dx in 0 until width && dy in 0 until height) Tile.entries[cells[dy*width+dx]]
            else fallback(x,y)
    }
}

object CaveLight {
    const val LUMEN=8
    const val PLAYER=4
    const val WISP=6
    const val PULSE_TICK_BUCKET=12L
    fun sample(world:Sandbox,left:Int,top:Int,width:Int,height:Int,placedOnly:Boolean=false,
               emitters:List<WispEmitter> = emptyList(),clockTicks:Long?=null):LightField =
        sampleInternal(left,top,width,height,floor(world.x).toInt(),floor(world.y).toInt(),
            if(placedOnly) world::isPlacedLumen else { _,_ -> true },emitters,clockTicks,world::tile)
    internal fun sampleRaster(current:Sandbox,left:Int,top:Int,width:Int,height:Int,
                              raster:FrameTerrainRaster,placedOnly:Boolean,emitters:List<WispEmitter>,
                              clockTicks:Long?=null,
                              haloTile:(Int,Int)->Tile=current::tile):LightField {
        require(raster.matches(current,left,top,width,height))
        return sampleInternal(left,top,width,height,floor(current.x).toInt(),floor(current.y).toInt(),
            if(placedOnly) current::isPlacedLumen else { _,_ -> true },emitters,clockTicks) { x,y ->
            raster.tileAtOrElse(x,y,haloTile)
        }
    }
    internal fun sampleTiles(left:Int,top:Int,width:Int,height:Int,playerX:Int,playerY:Int,tile:(Int,Int)->Tile):LightField =
        sampleTiles(left,top,width,height,playerX,playerY,{_,_->true},tile)
    internal fun sampleTiles(left:Int,top:Int,width:Int,height:Int,playerX:Int,playerY:Int,emits:(Int,Int)->Boolean,tile:(Int,Int)->Tile):LightField =
        sampleInternal(left,top,width,height,playerX,playerY,emits,emptyList(),null,tile)
    private fun sampleInternal(left:Int,top:Int,width:Int,height:Int,playerX:Int,playerY:Int,emits:(Int,Int)->Boolean,
                               emitters:List<WispEmitter>,clockTicks:Long?,tile:(Int,Int)->Tile):LightField {
        require(emitters.size<=LumenWisps.MAX_ACTIVE)
        require(width in 1..96 && height in 1..64)
        require(left>=Int.MIN_VALUE+LUMEN && left<=Int.MAX_VALUE-width-LUMEN)
        require(top>=Int.MIN_VALUE+LUMEN && top<=Int.MAX_VALUE-height-LUMEN)
        val w=width+2*LUMEN; val h=height+2*LUMEN
        val light=ByteArray(w*h); val air=BooleanArray(w*h)
        val frontier=IntArray(w*h)
        var head=0; var tail=0
        var lantern=-1
        var lumenSeed=0L
        var hasLumenEmitter=false
        for(r in 0 until h) for(c in 0 until w) {
            val x=left-LUMEN+c; val y=top-LUMEN+r
            val t=tile(x,y); val i=r*w+c
            air[i]=t==Tile.AIR
            if(t==Tile.LUMEN && emits(x,y)) {
                light[i]=LUMEN.toByte(); frontier[tail++]=i
                lumenSeed=lumenSeed xor (x.toLong()*-7046029254386353131L xor y.toLong()*-4417276706812531889L)
                hasLumenEmitter=true
            }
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
        if(clockTicks!=null && hasLumenEmitter) {
            val bucket=Math.floorDiv(clockTicks,PULSE_TICK_BUCKET)
            val offset=java.lang.Long.hashCode(lumenSeed xor (lumenSeed ushr 29)) and 7
            val baseWave=pulseWave(offset)
            val phase=Math.floorMod(bucket+offset.toLong(),8L).toInt()
            val pulse=(pulseWave(phase)-baseWave).coerceIn(-1,1)
            if(pulse!=0) for(i in crop.indices) {
                val level=crop[i].toInt()
                val x=left+i%width; val y=top+i/width
                var emitterCell=false
                for(emitter in emitters) if(emitter.x==x && emitter.y==y) { emitterCell=true; break }
                if(level>0 && level<LUMEN && (x!=playerX || y!=playerY) && !emitterCell)
                    crop[i]=(level+pulse).coerceIn(1,LUMEN).toByte()
            }
        }
        return LightField(left,top,width,height,crop)
    }

    private fun pulseWave(phase:Int)=when(phase) {
        1,2 -> 1
        4,5 -> -1
        else -> 0
    }
}

/** Simulation-thread cache, with no allocation on a repeat view. The world owns invalidation. */
class CaveLightWindow(private val placedOnly:Boolean=false) {
    private var field: LightField? = null
    private var world: Sandbox? = null
    private var epoch = -1L
    private var revision = -1L
    private var playerX = 0
    private var playerY = 0
    private var pulseBucket = Long.MIN_VALUE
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
        val tickBucket=Math.floorDiv(current.clockTicks,CaveLight.PULSE_TICK_BUCKET)
        val cached = field
        if (current === world && epoch == current.terrainEpoch && revision == current.lightRevision &&
            x == playerX && y == playerY &&
            e0==first && e1==second && tickBucket==pulseBucket && cached != null && cached.left == left && cached.top == top &&
            cached.width == width && cached.height == height) return cached
        val output = if(raster==null) CaveLight.sample(current,left,top,width,height,placedOnly,emitters,clockTicks=current.clockTicks)
            else CaveLight.sampleRaster(current,left,top,width,height,raster,placedOnly,emitters,clockTicks=current.clockTicks)
        world = current; epoch = current.terrainEpoch; revision = current.lightRevision
        playerX = x; playerY = y
        pulseBucket=tickBucket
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
