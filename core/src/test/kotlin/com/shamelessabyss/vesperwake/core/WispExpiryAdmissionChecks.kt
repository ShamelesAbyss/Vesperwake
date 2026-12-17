package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

fun checkWispExpiryAdmission() {
    for(invalidFirst in listOf(false,true)) {
        val bytes=Sandbox.begin(8).encode()
        val b=ByteBuffer.wrap(bytes).putInt(53,3) // v3 stock-only fixture; natural pose and terrain.
        b.putInt(bytes.size-4,CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
        val g=Sandbox.decode(bytes); val lane=LumenWisps()
        repeat(2) { check(lane.launch(g,0.0,-1.0)) }
        val expiry=LumenWisps.FLIGHT_TICKS+LumenWisps.LINGER_TICKS
        repeat((expiry-1).toInt()) { g.tick(); lane.step(g) }
        check(lane.list().size==LumenWisps.MAX_ACTIVE && lane.emitters().size==1)
        val full=g.encode()
        val previous=lane.list()
        check(!lane.launch(g,0.0,-1.0) && g.encode().contentEquals(full) && previous==lane.list())
        g.tick() // Worker ordering: world tick, admit explicit cast, then step the Wisp.
        check(g.clockTicks==expiry)
        val before=g.encode()
        if(invalidFirst) {
            check(!lane.launch(g,Double.NaN,0.0) && g.encode().contentEquals(before))
            check(lane.list().isEmpty() && lane.emitters().isEmpty())
        }
        check(lane.launch(g,0.0,-1.0) && g.count(Tile.LUMEN)==0)
        val cast=lane.list().single()
        check(cast==WispView(g.x,g.y,false) && lane.emitters().isEmpty())
        lane.step(g)
        check(lane.list().single()==cast && lane.emitters().isEmpty())
        g.tick(); lane.step(g)
        check(lane.list().single().y<cast.y)
    }
    println("Wisp expiry admission: full one tick early, exact-tick cast, invalid input unchanged, no extra motion")
}
