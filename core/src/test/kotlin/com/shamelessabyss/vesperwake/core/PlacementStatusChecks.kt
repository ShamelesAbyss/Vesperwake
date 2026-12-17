package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

private fun placementStock(base:Sandbox,moss:Int,earth:Int,stone:Int,lumen:Int):Sandbox {
    val bytes=base.encode()
    val b=ByteBuffer.wrap(bytes).position(41)
    b.putInt(moss).putInt(earth).putInt(stone).putInt(lumen)
    b.putInt(bytes.size-4,CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
    return Sandbox.decode(bytes)
}

fun checkPlacementStatus() {
    val bare=Sandbox.begin(8)
    val x=floor(bare.x).toInt()
    val top=(0..20).first{bare.tile(x,it)==Tile.MOSS}
    val body=floor(bare.y).toInt()
    val a=x+2
    val b=top-3
    fun checkOne(g:Sandbox,tx:Int,ty:Int,t:Tile,expects:PlacementStatus) {
        val before=g.encode()
        val epoch=g.terrainEpoch
        check(g.placementCheck(tx,ty,t)==expects)
        check(before.contentEquals(g.encode()) && epoch==g.terrainEpoch)
        val wrapped=Sandbox.decode(before)
        val placed=expects==PlacementStatus.READY
        check(g.placeWithResult(tx,ty,t)==if(placed) PlacementResult.Placed else PlacementResult.Rejected(expects))
        check(wrapped.place(tx,ty,t)==placed)
        check(wrapped.encode().contentEquals(g.encode()) && wrapped.terrainEpoch==g.terrainEpoch-epoch)
        if(expects!=PlacementStatus.READY) check(before.contentEquals(g.encode()) && epoch==g.terrainEpoch)
    }
    checkOne(bare,Int.MIN_VALUE,Int.MAX_VALUE,Tile.AIR,PlacementStatus.INVALID_MATERIAL)
    checkOne(bare,a,b,Tile.BEDROCK,PlacementStatus.INVALID_MATERIAL)
    checkOne(bare,Int.MAX_VALUE,Int.MIN_VALUE,Tile.EARTH,PlacementStatus.OUT_OF_REACH)
    checkOne(bare,x,top,Tile.EARTH,PlacementStatus.NO_STOCK)
    val g=placementStock(bare,2,2,2,2)
    checkOne(g,x,top,Tile.EARTH,PlacementStatus.OCCUPIED)
    checkOne(g,x,body,Tile.EARTH,PlacementStatus.BODY_OVERLAP)
    checkOne(g,a,b,Tile.EARTH,PlacementStatus.READY)
    check(g.tile(a,b)==Tile.EARTH && g.count(Tile.EARTH)==1 && g.terrainEpoch==1L)
    val naturalTop=(0..20).first{bare.tile(a,it)==Tile.MOSS}
    val stocked=placementStock(bare,2,2,2,2).encode()
    val cap=Sandbox.MAX_EDITS
    val bytes=ByteArray(74+cap*9)
    val f=ByteBuffer.wrap(bytes).put(stocked,0,57).putInt(cap)
    repeat(cap-1){f.putInt(1000+it).putInt(-80).put(Tile.STONE.ordinal.toByte())}
    f.putInt(a).putInt(naturalTop).put(Tile.AIR.ordinal.toByte())
    f.put(stocked,stocked.size-13,9).putInt(CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
    val capped=Sandbox.decode(bytes)
    checkOne(capped,a,b,Tile.STONE,PlacementStatus.EDIT_LIMIT)
    checkOne(capped,a,naturalTop,Tile.MOSS,PlacementStatus.READY)
    check(ByteBuffer.wrap(capped.encode()).getInt(57)==cap-1 && capped.tile(a,naturalTop)==Tile.MOSS)
    val alternate=Sandbox.decode(bytes)
    checkOne(alternate,a,naturalTop,Tile.STONE,PlacementStatus.READY)
    check(ByteBuffer.wrap(alternate.encode()).getInt(57)==cap && alternate.tile(a,naturalTop)==Tile.STONE)
    checkOne(capped,a,b,Tile.STONE,PlacementStatus.READY)
    check(ByteBuffer.wrap(capped.encode()).getInt(57)==cap)
    check(runCatching { PlacementResult.Rejected(PlacementStatus.READY) }.exceptionOrNull() is IllegalArgumentException)
    val obstructed=placementStock(bare,0,2,1,0)
    check(obstructed.placementCheck(a,b,Tile.EARTH)==PlacementStatus.READY)
    check(obstructed.placeWithResult(a,b,Tile.STONE)==PlacementResult.Placed)
    val collision=obstructed.encode(); val e=obstructed.terrainEpoch
    check(obstructed.placeWithResult(a,b,Tile.EARTH)==PlacementResult.Rejected(PlacementStatus.OCCUPIED))
    check(obstructed.encode().contentEquals(collision) && obstructed.terrainEpoch==e)
    val needStock=placementStock(bare,0,1,0,0)
    check(needStock.placementCheck(a,b,Tile.EARTH)==PlacementStatus.READY)
    check(needStock.placeWithResult(a,b+1,Tile.EARTH)==PlacementResult.Placed)
    val sold=needStock.encode(); val soldEpoch=needStock.terrainEpoch
    check(needStock.placeWithResult(a,b,Tile.EARTH)==PlacementResult.Rejected(PlacementStatus.NO_STOCK))
    check(needStock.encode().contentEquals(sold) && needStock.terrainEpoch==soldEpoch)
    println("Placement reasons: seven outcomes; stale preview cannot authorize an occupied target or spent stock")
}
