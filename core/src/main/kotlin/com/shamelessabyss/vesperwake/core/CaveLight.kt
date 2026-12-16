package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

class LightField internal constructor(val left:Int,val top:Int,val width:Int,val height:Int,private val levels:ByteArray) {
    fun at(x:Int,y:Int):Int {
        val dx=x.toLong()-left; val dy=y.toLong()-top
        if(dx<0 || dy<0 || dx>=width || dy>=height) return 0
        return levels[dy.toInt()*width+dx.toInt()].toInt()
    }
}

object CaveLight {
    const val LUMEN=8
    const val PLAYER=4
    const val WISP=6
    fun sample(world:Sandbox,left:Int,top:Int,width:Int,height:Int,placedOnly:Boolean=false,
               emitters:List<WispEmitter> = emptyList()):LightField =
        sampleInternal(left,top,width,height,floor(world.x).toInt(),floor(world.y).toInt(),
            if(placedOnly) world::isPlacedLumen else { _,_ -> true },emitters,world::tile)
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
               emitters:List<WispEmitter> = emptyList()): LightField {
        require(emitters.size<=LumenWisps.MAX_ACTIVE)
        val e0=emitters.getOrNull(0)
        val e1=emitters.getOrNull(1)
        val x = floor(current.x).toInt()
        val y = floor(current.y).toInt()
        val cached = field
        if (current === world && epoch == current.terrainEpoch && x == playerX && y == playerY &&
            e0==first && e1==second && cached != null && cached.left == left && cached.top == top &&
            cached.width == width && cached.height == height) return cached
        val output = CaveLight.sample(current, left, top, width, height, placedOnly, emitters)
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
