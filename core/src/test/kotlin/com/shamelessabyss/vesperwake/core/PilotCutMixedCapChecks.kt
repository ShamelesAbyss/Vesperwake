package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

/** Saturate the edit journal and Stone separately; prove a two-cell net-zero Pilot Cut. */
fun checkPilotCutMixedLedgerAtCap() {
    val trail=Sandbox.begin(-117L)
    repeat(40){trail.tick()}
    fun mine(cell:ToolRay.Cell, vertical:Boolean) {
        val tile=trail.tile(cell.x,cell.y)
        val effort=trail.requiredMiningTicks(tile)
        check(effort>0)
        repeat(effort){i->
            trail.tick()
            val dx=if(vertical) 0.0 else cell.x+.5-trail.x
            val dy=if(vertical) 1.0 else cell.y+.5-trail.y
            check(ToolRay.trace(trail.x,trail.y,dx,dy,1.0,trail::tile).mine==cell)
            check(trail.workMine(cell.x,cell.y)==if(i+1==effort) MineResult.MINED else MineResult.WORKING)
        }
    }
    mine(ToolRay.Cell(4,9),false)
    for(y in 9..16) { mine(ToolRay.Cell(3,y),true); repeat(45){trail.tick()} }
    check(floor(trail.y+.76).toInt()==22 && trail.count(Tile.MOSS)==2 && trail.count(Tile.STONE)==3)
    check(trail.craftMossboundPick())
    val first=ToolRay.Cell(2,21); val second=ToolRay.Cell(1,21)
    val fresh=Sandbox.begin(-117L)
    check(fresh.tile(first.x,first.y)==Tile.AIR && fresh.tile(second.x,second.y)==Tile.STONE)
    check(ToolRay.trace(trail.x,trail.y,-1.0,0.0,1.0,trail::tile).build==first)
    check(trail.place(first.x,first.y,Tile.STONE) && trail.count(Tile.MOSS)==1 && trail.count(Tile.STONE)==0)
    val baseline=trail.encode()
    val countOffset=57; val stoneOffset=49; val editSize=9; val cap=Sandbox.MAX_EDITS
    val baselineEditCount=ByteBuffer.wrap(baseline).getInt(countOffset)
    fun saturated(stone:Int):Sandbox {
        val loaded=ByteArray(baseline.size+(cap-baselineEditCount)*editSize)
        val endEdits=countOffset+4+baselineEditCount*editSize
        val b=ByteBuffer.wrap(loaded)
        b.put(baseline,0,endEdits).putInt(countOffset,cap).putInt(stoneOffset,stone)
        repeat(cap-baselineEditCount){i->b.putInt(1000+i).putInt(-80).put(Tile.STONE.ordinal.toByte())}
        b.put(baseline,endEdits,baseline.size-endEdits-4)
        b.putInt(CRC32().apply{update(loaded,0,loaded.size-4)}.value.toInt())
        return Sandbox.decode(loaded)
    }
    fun editAt(b:ByteArray,x:Int,y:Int):Tile?{
        val read=ByteBuffer.wrap(b); val n=read.getInt(countOffset)
        repeat(n){i->
            val at=countOffset+4+i*editSize
            if(read.getInt(at)==x && read.getInt(at+4)==y) return Tile.entries[read.get(at+8).toInt()]
        }
        return null
    }
    fun pointedAt(w:Sandbox)=ToolRay.trace(w.x,w.y,-1.0,0.0,1.0,w::tile).mine
    val denied=saturated(cap-1)
    val deniedBefore=denied.encode(); val deniedEpoch=denied.terrainEpoch
    check(pointedAt(denied)==first)
    check(!denied.pilotCut(first.x,first.y,-1) && denied.terrainEpoch==deniedEpoch)
    check(denied.encode().contentEquals(deniedBefore) && denied.count(Tile.STONE)==cap-1 && denied.count(Tile.MOSS)==1)
    val accepted=saturated(cap-2)
    val before=accepted.encode(); val acceptedEpoch=accepted.terrainEpoch
    check(pointedAt(accepted)==first)
    check(editAt(before,first.x,first.y)==Tile.STONE && editAt(before,second.x,second.y)==null)
    check(accepted.pilotCut(first.x,first.y,-1) && accepted.terrainEpoch==acceptedEpoch+1)
    val after=accepted.encode()
    check(ByteBuffer.wrap(after).getInt(countOffset)==cap && accepted.count(Tile.STONE)==cap && accepted.count(Tile.MOSS)==0)
    check(editAt(after,first.x,first.y)==null && editAt(after,second.x,second.y)==Tile.AIR)
    check(accepted.tile(1,22)==Tile.STONE && accepted.tile(2,22)==Tile.STONE)
    check(!accepted.pilotCut(first.x,first.y,-1) && accepted.encode().contentEquals(after))
    val reopened=Sandbox.decode(after)
    check(reopened.encode().contentEquals(after) && reopened.tile(first.x,first.y)==Tile.AIR && reopened.tile(second.x,second.y)==Tile.AIR)
    check(reopened.count(Tile.STONE)==cap && reopened.count(Tile.MOSS)==0)
    println("PILOT_MIXED_CAP_PASS: two-Stone atomic grant, one-Moss cost, net-zero journal at $cap; full-output refusal byte-neutral")
}
