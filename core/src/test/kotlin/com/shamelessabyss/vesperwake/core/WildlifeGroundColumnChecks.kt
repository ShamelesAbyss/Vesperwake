package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

fun checkWildlifeGroundColumnParity() {
    var columns=0
    for(seed in -32L..31L) for(time in listOf(0L,8000L)) {
        val raw=Sandbox.begin(seed).encode()
        val b=ByteBuffer.wrap(raw).putInt(45,3).putInt(49,3).putLong(raw.size-13,time)
        b.putInt(raw.size-4,CRC32().apply { update(raw,0,raw.size-4) }.value.toInt())
        val pristine=Sandbox.decode(raw)
        val edited=Sandbox.decode(raw)
        val x=floor(edited.x).toInt(); val y=floor(edited.y).toInt()
        check(edited.place(x-2,y-2,Tile.EARTH) && edited.place(x+2,y-4,Tile.STONE))
        val turf=edited.groundDatum(x-1)
        check(edited.mine(x-1,turf) && edited.mine(x-1,turf+1))
        for(w in listOf(pristine,edited)) {
            val before=w.encode()
            for(c in (-80..80).toList()+listOf(Int.MIN_VALUE,-1_000_000,-999_999,999_999,1_000_000,Int.MAX_VALUE)) {
                val old=(-96..18).firstNotNullOfOrNull{row ->
                    w.tile(c,row).takeIf{it!=Tile.AIR}?.let{Sandbox.WildlifeGround(row,it)}
                }
                check(w.firstWildlifeGround(c)==old)
                columns++
            }
            check(before.contentEquals(w.encode()))
        }
    }
    check(columns==42_752)
    println("Wildlife first-solid: exact frozen tile-scan parity on $columns signed and edited columns")
}
