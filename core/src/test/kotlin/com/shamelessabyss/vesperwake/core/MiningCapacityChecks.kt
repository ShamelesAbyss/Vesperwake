package com.shamelessabyss.vesperwake.core
import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

fun checkMiningCapacity() {
    val source=Sandbox.begin(8L); repeat(20){source.tick()}
    val x=floor(source.x).toInt()
    val y=(1..18).first { source.tile(x,it)==Tile.MOSS }+1
    val px=x+2; val py=floor(source.y).toInt()-2
    check(source.tile(px,py)==Tile.AIR)
    val prior=source.encode()
    val n=Sandbox.MAX_EDITS
    val bytes=ByteArray(prior.size+n*9)
    val out=ByteBuffer.wrap(bytes).put(prior,0,57).putInt(n)
    repeat(n-1) { out.putInt(1000+it).putInt(-80).put(Tile.STONE.ordinal.toByte()) }
    out.putInt(px).putInt(py).put(Tile.STONE.ordinal.toByte())
    out.put(prior,prior.size-13,9)
    out.putInt(CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
    val full=Sandbox.decode(bytes)
    check(full.tile(x,y)==Tile.EARTH && full.count(Tile.EARTH)==0)
    repeat(30) {
        check(full.workMine(x,y)==MineResult.EDIT_LIMIT && full.miningProgress==0)
        full.tick()
    }
    check(full.tile(x,y)==Tile.EARTH && full.count(Tile.EARTH)==0)
    val strike=full.requiredMiningTicks(Tile.STONE)
    repeat(strike) { i ->
        check(full.workMine(px,py)==if(i==strike-1) MineResult.MINED else MineResult.WORKING)
        full.tick()
    }
    check(full.tile(px,py)==Tile.AIR)
    check(full.workMine(x,y)==MineResult.WORKING)
    val maxStock=prior.clone()
    ByteBuffer.wrap(maxStock).putInt(45,n)
        .putInt(maxStock.size-4,CRC32().apply { update(maxStock,0,maxStock.size-4) }.value.toInt())
    val stocked=Sandbox.decode(maxStock)
    check(stocked.workMine(x,y)==MineResult.STOCK_LIMIT && stocked.miningProgress==0)
    println("Mining limits: no impossible work, no terrain/inventory mutation, canonical edit recovery")
}
