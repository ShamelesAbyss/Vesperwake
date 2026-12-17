package com.shamelessabyss.vesperwake.core

/** One play-session witness, not a saved achievement or an audio/hardware measurement. */
class SwitchbackJournal {
    private data class Attempt(
        val world:Sandbox,val x:Int,val y:Int,val direction:Int,
        val origin:Long,val terrainEpoch:Long,var tick:Long,var phase:Int=0,
    )
    private var attempt:Attempt?=null
    var completed=false
        private set

    /** Trusted world lane: call once, immediately after an already-committed Switchback Step. */
    fun armAfterBuild(world:Sandbox,x:Int,y:Int,direction:Int):Boolean {
        if(completed) return false
        attempt=null
        if((direction!=1 && direction!=-1) || x !in -1_000_000..1_000_000 || y !in -95..127) return false
        val origin=world.groundedCell()
        if(origin==Long.MIN_VALUE || origin==cell(x,y) || origin==cell(x+direction,y-1)) return false
        if(world.tile(x,y)!=Tile.STONE || world.tile(x+direction,y)!=Tile.STONE ||
            world.tile(x+direction,y-1)!=Tile.STONE) return false
        attempt=Attempt(world,x,y,direction,origin,world.terrainEpoch,world.clockTicks)
        return true
    }

    /** Call after each completed fixed tick, after the final terrain mutation for that tick. */
    fun observe(world:Sandbox):Boolean {
        val a=attempt ?:return false
        // Any terrain edit conservatively ends the witness, even if a block was restored before sampling.
        if(a.world!==world || a.terrainEpoch!=world.terrainEpoch) {
            attempt=null
            return false
        }
        val tick=world.clockTicks
        if(tick==a.tick) return false
        if(tick-1L!=a.tick) {
            attempt=null
            return false
        }
        a.tick=tick
        val support=world.groundedCell()
        if(support==Long.MIN_VALUE) return false
        val lower=cell(a.x,a.y)
        val upper=cell(a.x+a.direction,a.y-1)
        a.phase=when {
            support==lower && a.phase in 2..3 -> 3
            support==lower -> 1
            support==upper && a.phase in 1..2 -> 2
            support==a.origin && a.phase==3 -> {
                completed=true
                attempt=null
                return true
            }
            else -> 0
        }
        return false
    }

    fun reset() {
        attempt=null
        completed=false
    }

    private fun cell(x:Int,y:Int)=(x.toLong() shl 32) or (y.toLong() and 0xffffffffL)

    companion object {
        val PAGE=JournalPage("The Way You Made",
            "You climbed both treads of your Switchback Step and came back to the footing you started on.",
            "Recorded for this play session. No items are awarded.")
    }
}
