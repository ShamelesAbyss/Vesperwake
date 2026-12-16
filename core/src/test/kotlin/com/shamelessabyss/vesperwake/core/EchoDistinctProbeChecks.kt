package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

fun checkEchoDistinctProbes() {
    var reads=0L; var searches=0; var findings=0
    for(seed in -24L..23L) {
        val raw=Sandbox.begin(seed).encode()
        val b=ByteBuffer.wrap(raw).putInt(53,1)
        b.putInt(raw.size-4,CRC32().apply{update(raw,0,raw.size-4)}.value.toInt())
        val w=Sandbox.decode(raw)
        val px=floor(w.x).toInt(); val py=floor(w.y).toInt()
        check(w.place(px+2,py-2,Tile.LUMEN))
        val before=w.encode()
        for(y in py-3..32 step 2) for(x in px-9..px+9 step 2) {
            val unique=HashSet<Long>()
            val found=LumenEcho.locate(x,y){a,b->
                reads++
                check(unique.add((a.toLong() shl 32) or (b.toLong() and 0xffffffffL)))
                val tile=w.tile(a,b)
                if(tile==Tile.LUMEN && w.isPlacedLumen(a,b)) Tile.STONE else tile
            }
            if(found!=null) findings++
            searches++
        }
        check(before.contentEquals(w.encode()))
    }
    // Named legacy-terrain snapshot: investigate any change to seed results, don't relax silently.
    check(searches==7210 && findings==399 && reads==129_761L)
    println("Echo unique tile probes: $searches seeded searches, $findings discoveries, $reads reads")
}
