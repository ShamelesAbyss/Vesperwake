package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot

data class WispEmitter(val x:Int,val y:Int)

data class WispView(val x:Double,val y:Double,val settled:Boolean)

/** Camera-independent game light. Casts cost one earned lumen. A loaded world starts with no lingering wisps. */
class LumenWisps {
    companion object {
        const val MAX_ACTIVE=2
        const val FLIGHT_TICKS=26L
        const val LINGER_TICKS=180L
        private const val PACE=.32

        /** A sub-tile segment crosses at most one boundary per axis, including exact corner checks. */
        internal fun clearSegment(x:Double,y:Double,nx:Double,ny:Double,tile:(Int,Int)->Tile):Boolean {
            if(!(x.isFinite() && y.isFinite() && nx.isFinite() && ny.isFinite()) ||
                abs(x)>1_000_000 || abs(y)>1_000_000 || abs(nx)>1_000_000 || abs(ny)>1_000_000 ||
                abs(nx-x)>.5 || abs(ny-y)>.5) return false
            val ix=floor(x).toInt(); val iy=floor(y).toInt()
            val fx=floor(nx).toInt(); val fy=floor(ny).toInt()
            if(tile(ix,iy)!=Tile.AIR || tile(fx,fy)!=Tile.AIR) return false
            if(fx==ix || fy==iy) return true
            val xt=(maxOf(ix,fx)-x)/(nx-x); val yt=(maxOf(iy,fy)-y)/(ny-y)
            return when {
                abs(xt-yt)<=1e-10 -> tile(fx,iy)==Tile.AIR && tile(ix,fy)==Tile.AIR
                xt<yt -> tile(fx,iy)==Tile.AIR
                else -> tile(ix,fy)==Tile.AIR
            }
        }
    }

    private data class Flight(var x:Double,var y:Double,val dx:Double,val dy:Double,val start:Long,var settled:Long=-1)
    private var owner:Sandbox?=null
    private var lastTick=-1L
    private val flights=ArrayList<Flight>(MAX_ACTIVE)
    private var lamps:List<WispEmitter> = emptyList()

    private fun bind(world:Sandbox) {
        if(owner!==world) { owner=world; clear() }
    }
    fun clear() { flights.clear(); lamps=emptyList(); lastTick=-1L }
    fun launch(world:Sandbox,ax:Double,ay:Double):Boolean {
        bind(world)
        // The world advances before input admission. Free expired slots without moving any wisp.
        if(flights.removeAll{expired(it,world.clockTicks)}) refreshEmitters()
        if(flights.size>=MAX_ACTIVE || world.clockTicks>Long.MAX_VALUE-FLIGHT_TICKS-LINGER_TICKS ||
            !ax.isFinite() || !ay.isFinite()) return false
        val scale=maxOf(abs(ax),abs(ay)); if(scale<=1e-12) return false
        val x=ax/scale; val y=ay/scale; val n=hypot(x,y)
        val dx=x/n*PACE; val dy=y/n*PACE
        if(!clearSegment(world.x,world.y,world.x+dx,world.y+dy,world::tile) || !world.spendLumenCharge()) return false
        flights.add(Flight(world.x,world.y,dx,dy,world.clockTicks))
        return true
    }
    private fun expired(f:Flight,t:Long):Boolean =
        t-f.start>=FLIGHT_TICKS+LINGER_TICKS || (f.settled>=0 && t-f.settled>=LINGER_TICKS)

    private fun refreshEmitters() {
        lamps=flights.asSequence().filter{it.settled>=0}
            .map{WispEmitter(floor(it.x).toInt(),floor(it.y).toInt())}.distinct().toList()
    }

    fun step(world:Sandbox) {
        bind(world)
        val t=world.clockTicks
        if(t<=lastTick) return
        lastTick=t
        var updateLamps=false
        var i=0
        while(i<flights.size) {
            val f=flights[i]
            if(expired(f,t) || world.tile(floor(f.x).toInt(),floor(f.y).toInt())!=Tile.AIR) {
                if(f.settled>=0) updateLamps=true
                flights.removeAt(i)
                continue
            }
            if(f.settled<0 && t>f.start) {
                val nx=f.x+f.dx; val ny=f.y+f.dy
                if(t-f.start>=FLIGHT_TICKS || !clearSegment(f.x,f.y,nx,ny,world::tile)) {
                    f.settled=minOf(t,f.start+FLIGHT_TICKS)
                    updateLamps=true
                } else {
                    f.x=nx; f.y=ny
                }
            }
            i++
        }
        if(updateLamps) refreshEmitters()
    }
    fun emitters():List<WispEmitter> = lamps
    fun list():List<WispView> =
        if(flights.isEmpty()) emptyList() else flights.map { WispView(it.x,it.y,it.settled>=0) }
}
