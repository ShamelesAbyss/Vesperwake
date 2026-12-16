package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

// Frozen reference sweep: retain for exact pixel parity, not for ordinary use.
internal object ReferenceCaveLight {
    const val LUMEN=8
    const val PLAYER=4
    fun sample(world:Sandbox,left:Int,top:Int,width:Int,height:Int):LightField =
        sampleTiles(left,top,width,height,floor(world.x).toInt(),floor(world.y).toInt(),world::tile)
    internal fun sampleTiles(left:Int,top:Int,width:Int,height:Int,playerX:Int,playerY:Int,tile:(Int,Int)->Tile):LightField {
        require(width in 1..96 && height in 1..64)
        require(left>=Int.MIN_VALUE+LUMEN && left<=Int.MAX_VALUE-width-LUMEN)
        require(top>=Int.MIN_VALUE+LUMEN && top<=Int.MAX_VALUE-height-LUMEN)
        val w=width+2*LUMEN; val h=height+2*LUMEN
        val light=ByteArray(w*h); val air=BooleanArray(w*h)
        for(r in 0 until h) for(c in 0 until w) {
            val x=left-LUMEN+c; val y=top-LUMEN+r
            val t=tile(x,y); val i=r*w+c
            air[i]=t==Tile.AIR
            if(t==Tile.LUMEN) light[i]=LUMEN.toByte()
            else if(air[i]&&x==playerX&&y==playerY) light[i]=PLAYER.toByte()
        }
        for(level in LUMEN downTo 2) for(r in 0 until h) for(c in 0 until w) {
            val i=r*w+c
            if(light[i].toInt()!=level) continue
            val next=(level-1).toByte()
            if(c>0 && air[i-1] && light[i-1]<next) light[i-1]=next
            if(c+1<w && air[i+1] && light[i+1]<next) light[i+1]=next
            if(r>0 && air[i-w] && light[i-w]<next) light[i-w]=next
            if(r+1<h && air[i+w] && light[i+w]<next) light[i+w]=next
        }
        val crop=ByteArray(width*height)
        for(row in 0 until height) {
            val start=(row+LUMEN)*w+LUMEN
            light.copyInto(crop,row*width,start,start+width)
        }
        return LightField(left,top,width,height,crop)
    }
}
