package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

fun checkWildlife() {
    fun patch(w:Sandbox, update:(ByteBuffer)->Unit):Sandbox {
        val s=w.encode(); val b=ByteBuffer.wrap(s); update(b)
        val crc=CRC32().apply { update(s,0,s.size-4) }
        b.putInt(s.size-4,crc.value.toInt())
        return Sandbox.decode(s)
    }
    fun near(w:Sandbox,a:Sighting)=patch(w) { b -> b.putDouble(16,a.x+.5); b.putDouble(24,a.ground-.75) }
    var flee=false; var warn=false; var guard=false
    var reaches=0
    for(seed in 0L..63L) {
        val day=Sandbox(seed); val animals=Wildlife.nearby(day)
        check(animals.none { it.species==Species.GLASSBACK })
        animals.firstOrNull { it.x>=0 }?.let { flee=flee || Wildlife.nearby(near(day,it)).any { it.intent==Intent.FLEE } }
        val night=patch(day) { b -> b.putLong(b.capacity()-13,Sandbox.DAY_TICKS*3/4) }
        val dark=Wildlife.nearby(night)
        check(dark.size<=Wildlife.MAX && dark.map { it.id }.distinct().size==dark.size)
        check(dark==Wildlife.nearby(Sandbox.decode(night.encode())))
        dark.firstOrNull { it.species==Species.GLASSBACK }?.let {
            warn=warn || Wildlife.nearby(near(night,it)).any { a -> a.intent==Intent.WARN }
        }
        guard=guard || dark.any { it.intent==Intent.GUARD }
        for(a in dark) check(night.tile(a.x,a.ground)!=Tile.AIR && night.tile(a.x,a.ground-1)==Tile.AIR)
        for(x in -12..12 step 6) for(y in 16..64 step 8) {
            val here=day.listeningReach(x,y) ?: continue
            check(day.tile(here.lightX,here.lightY)==Tile.LUMEN)
            check(here==Sandbox.decode(day.encode()).listeningReach(x,y))
            reaches++
        }
    }
    check(flee && warn && guard && reaches>0)
    println("Wildlife: 64 seeds checked flee, warning, night guards and $reaches landmark observations")
}
