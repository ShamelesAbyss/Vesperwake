package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

fun checkScalarSkyParity() {
    val open=Sandbox.begin(6L)
    val roof=Sandbox.begin(6L)
    repeat(25){roof.tick()}
    val moss=ToolRay.Cell(floor(roof.x).toInt(),8)
    check(ToolRay.trace(roof.x,roof.y,0.0,1.0,1.0,roof::tile).mine==moss)
    check(roof.workMine(moss.x,moss.y)==MineResult.MINED)
    val dx=-.5-roof.x;val dy=5.5-roof.y
    val strength=(kotlin.math.hypot(dx,dy)-ToolRay.MIN_RANGE)/(ToolRay.MAX_RANGE-ToolRay.MIN_RANGE)
    check(ToolRay.trace(roof.x,roof.y,dx,dy,strength,roof::tile).build==ToolRay.Cell(-1,5))
    check(roof.place(-1,5,Tile.MOSS))
    val shaft=Sandbox.begin(6L)
    repeat(9){shaft.tick(Input(1))}
    val at=floor(shaft.x).toInt()
    for(y in 8..12) {
        val work=shaft.requiredMiningTicks(shaft.tile(at,y))
        repeat(work){i->
            shaft.tick()
            check(ToolRay.trace(shaft.x,shaft.y,0.0,1.0,1.0,shaft::tile).mine==ToolRay.Cell(at,y))
            check(shaft.workMine(at,y)==if(i+1==work) MineResult.MINED else MineResult.WORKING)
        }
    }
    fun dense(w:Sandbox):ByteArray {
        val b=w.encode(); val countOffset=57; val old=ByteBuffer.wrap(b).getInt(countOffset)
        val end=countOffset+4+9*old
        val records=Sandbox.MAX_EDITS
        val result=ByteArray(b.size+(records-old)*9)
        val out=ByteBuffer.wrap(result)
        out.put(b,0,end).putInt(countOffset,records)
        repeat(records-old){i->out.putInt(1000+i).putInt(-80).put(Tile.STONE.ordinal.toByte())}
        out.put(b,end,b.size-end-4)
        out.putInt(CRC32().apply{update(result,0,result.size-4)}.value.toInt())
        return result
    }
    fun version(v3:ByteArray,v:Int):ByteArray {
        if(v==3)return v3
        val out=v3.copyOf(v3.size-if(v==2)1 else 9)
        ByteBuffer.wrap(out).putInt(4,v).putInt(out.size-4,CRC32().apply{update(out,0,out.size-4)}.value.toInt())
        return out
    }
    val worlds=(-16L..16L).map(Sandbox::begin).toMutableList()
    val cases=listOf(open,roof,shaft)
    for(g in cases) for(v in 1..3) {
        worlds+=Sandbox.decode(version(g.encode(),v))
        worlds+=Sandbox.decode(version(dense(g),v))
    }
    val columns=listOf(Int.MIN_VALUE,-1_000_000,-999_999,-192,-97,-4,-2,-1,0,1,3,95,96,1_000,9_000,999_999,1_000_000,Int.MAX_VALUE)
    val tops=listOf(Int.MIN_VALUE,-124,-97,-96,-95,-80,-79,0,5,6,7,9,14,18,64,127,128,129,Int.MAX_VALUE)
    var comparisons=0
    for(g in worlds) {
        val saved=g.encode(); val epoch=g.terrainEpoch
        for(x in columns) for(y in tops) {
            check(g.openSkyAboveColumn(x,y)==g.openSkyAbove(x,y,1).single()){"seed=${g.seed} x=$x y=$y"}
            comparisons++
        }
        check(g.encode().contentEquals(saved) && g.terrainEpoch==epoch)
    }
    val probe=RainShelterProbe()
    val denseOpen=Sandbox.decode(dense(open));val denseRoof=Sandbox.decode(dense(roof))
    check(!probe.sheltered(denseOpen,-1,7) && probe.sheltered(denseRoof,-1,7) && !probe.sheltered(denseRoof,-2,7))
    check(!probe.sheltered(denseOpen,-1,7) && probe.sheltered(denseOpen,1,9))
    check(comparisons==17_442)
    println("SCALAR_SKY_PARITY_PASS: $comparisons exact calls incl. sparse and dense v1–v3, boundary and genuine roof/shaft")
}
