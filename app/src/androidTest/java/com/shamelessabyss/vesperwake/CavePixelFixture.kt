package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.CaveLightWindow
import com.shamelessabyss.vesperwake.core.CaveStrata
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.StrataWindow
import com.shamelessabyss.vesperwake.core.Tile
import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.abs

/** Authored static save position only: natural terrain, no items, no claims of player traversal. */
internal fun qualifyCavePixelFixture():ByteArray {
    val bytes=Sandbox.begin(0L).encode()
    val buffer=ByteBuffer.wrap(bytes)
    check(buffer.getInt(4)==3 && buffer.getInt(57)==0)
    buffer.putDouble(16,13.5).putDouble(24,28.28)
    buffer.putInt(bytes.size-4,CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
    val world=Sandbox.decode(bytes)
    check(Tile.entries.all { world.count(it)==0 })
    val light=CaveLightWindow(placedOnly=true)
    val strata=checkNotNull(StrataWindow().sample(world,5,16))
    for(i in 0..60) {
        check(abs(world.x-13.5)<.01 && abs(world.y-28.28)<.04)
        val actual=light.sample(world,5,21,16,14)
        check(world.tile(16,25)==Tile.AIR && world.tile(16,26)==Tile.AIR && world.tile(15,28)==Tile.AIR)
        check(25-strata.elevation(11)==CaveStrata.depth(2)-1)
        check(26-strata.elevation(11)==CaveStrata.depth(2))
        check(28-strata.elevation(10) in CaveStrata.depth(2) until CaveStrata.depth(3))
        check(actual.at(16,25)==0 && actual.at(16,26)==0 && actual.at(15,28)==2)
        check(actual.at(7,26)==0) { "Legacy natural-ore light must remain off" }
        world.tick()
    }
    return bytes
}
