package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.MineResult
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.ToolRay
import java.nio.ByteBuffer
import java.util.zip.CRC32

/** Debug fixture only: real earned first edit, synthetic capacity to test refusals. */
internal fun cappedMiningFixture():ByteArray {
    val start=Sandbox.begin(8L)
    repeat(20){ start.tick() }
    val moss=ToolRay.Cell(0,10)
    check(start.tile(moss.x,moss.y)==Tile.MOSS)
    val effort=start.requiredMiningTicks(Tile.MOSS)
    repeat(effort) { i ->
        check(ToolRay.trace(start.x,start.y,0.0,1.0,.8,start::tile).mine==moss)
        check(start.workMine(moss.x,moss.y)==if(i+1==effort) MineResult.MINED else MineResult.WORKING)
        start.tick()
    }
    repeat(20){ start.tick() }
    val earth=ToolRay.Cell(0,11)
    check(start.count(Tile.MOSS)==1 && start.count(Tile.EARTH)==0 && start.tile(earth.x,earth.y)==Tile.EARTH)
    check(ToolRay.trace(start.x,start.y,0.0,1.0,.8,start::tile).mine==earth)
    val original=start.encode()
    check(original.size==83) // v3 plus exactly one 9-byte edit.
    val patched=original.copyOf()
    val header=ByteBuffer.wrap(patched)
    check(header.getInt(4)==3)
    val earthOffset=4+4+8+8+8+8+1+4*(Tile.EARTH.ordinal-Tile.MOSS.ordinal)
    check(header.getInt(earthOffset)==0)
    header.putInt(earthOffset,Sandbox.MAX_EDITS)
    header.putInt(patched.size-4,CRC32().apply { update(patched,0,patched.size-4) }.value.toInt())
    val probe=Sandbox.decode(patched)
    check(probe.encode().contentEquals(patched))
    val epoch=probe.terrainEpoch
    repeat(60) {
        probe.tick()
        check(ToolRay.trace(probe.x,probe.y,0.0,1.0,.8,probe::tile).mine==earth)
        check(probe.workMine(earth.x,earth.y)==MineResult.STOCK_LIMIT)
        check(probe.miningFractionAt(earth.x,earth.y)==0f && probe.terrainEpoch==epoch &&
            probe.count(Tile.EARTH)==Sandbox.MAX_EDITS && probe.tile(earth.x,earth.y)==Tile.EARTH)
    }
    return patched
}
