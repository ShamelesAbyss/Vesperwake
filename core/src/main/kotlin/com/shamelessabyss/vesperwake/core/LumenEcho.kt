package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

data class EchoDiscovery(val x:Int,val y:Int,val airDistance:Int) {
    val toneIndex get()=(LumenEcho.RANGE-airDistance).coerceIn(0,6)
}

/** An explicit request spends a lumen only after finding real natural ore via connected air. */
class LumenEcho {
    companion object {
        const val RANGE=7
        const val COOLDOWN=90L
        private const val WIDTH=RANGE*2+1
        private const val UNSEEN=-1
        private const val SOLID=-2
        private val DX=intArrayOf(-1,1,0,0)
        private val DY=intArrayOf(0,0,-1,1)

        internal fun locate(x:Int,y:Int,tile:(Int,Int)->Tile):EchoDiscovery? {
            if(x !in -1_000_000..1_000_000 || y !in -96..127 || tile(x,y)!=Tile.AIR) return null
            val distance=IntArray(WIDTH*WIDTH){UNSEEN}
            val queue=IntArray(distance.size)
            val center=RANGE*WIDTH+RANGE
            distance[center]=0; queue[0]=center
            var head=0; var tail=1
            while(head<tail) {
                val i=queue[head++]; val steps=distance[i]+1
                if(steps>RANGE) continue
                for(j in 0..3) {
                    val u=i%WIDTH+DX[j]; val v=i/WIDTH+DY[j]
                    if(u !in 0 until WIDTH || v !in 0 until WIDTH) continue
                    val n=v*WIDTH+u
                    if(distance[n]!=UNSEEN) continue
                    val gx=x+u-RANGE; val gy=y+v-RANGE
                    when(tile(gx,gy)) {
                        Tile.LUMEN -> return EchoDiscovery(gx,gy,steps)
                        Tile.AIR -> { distance[n]=steps; queue[tail++]=n }
                        else -> distance[n]=SOLID
                    }
                }
            }
            return null
        }
    }
    fun stillThere(world:Sandbox,mark:EchoDiscovery):Boolean =
        world.tile(mark.x,mark.y)==Tile.LUMEN && !world.isPlacedLumen(mark.x,mark.y)

    private var next=0L
    private var owner:Sandbox?=null
    fun pulse(world:Sandbox):EchoDiscovery? {
        if(owner!==world) { owner=world; next=0 }
        val tick=world.clockTicks
        if(tick<next || tick>Long.MAX_VALUE-COOLDOWN || world.count(Tile.LUMEN)<=0) return null
        val found=locate(floor(world.x).toInt(),floor(world.y).toInt()) { x,y ->
            val t=world.tile(x,y)
            if(t==Tile.LUMEN && world.isPlacedLumen(x,y)) Tile.STONE else t
        } ?: return null
        if(!world.spendLumenCharge()) return null
        next=tick+COOLDOWN
        return found
    }
}
