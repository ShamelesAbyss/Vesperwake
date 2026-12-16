package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

fun checkMining() {
    val world=Sandbox(7)
    val top=(0..20).first { world.tile(0,it)==Tile.MOSS }
    val target=top+1
    val before=world.encode()
    check(!world.craftMossboundPick() && before.contentEquals(world.encode()))
    check(world.workMine(500,500)==MineResult.REJECTED)
    check(world.workMine(0,target)==MineResult.WORKING && world.miningProgress==1)
    repeat(128) { check(world.workMine(0,target)==MineResult.ALREADY_WORKED) }
    check(world.workMine(0,target+1)==MineResult.ALREADY_WORKED)
    check(world.tile(0,target)==Tile.EARTH && world.count(Tile.EARTH)==0)
    world.cancelMining()
    check(world.workMine(0,target)==MineResult.ALREADY_WORKED)
    world.tick(); check(world.workMine(0,target)==MineResult.WORKING && world.miningProgress==1)
    world.tick(); world.tick()
    check(world.workMine(0,target)==MineResult.WORKING && world.miningProgress==1)
    repeat(3) { world.tick(); check(world.workMine(0,target)==MineResult.WORKING) }
    world.tick(); check(world.workMine(0,target)==MineResult.MINED && world.count(Tile.EARTH)==1)
    fun crc(bytes:ByteArray) {
        ByteBuffer.wrap(bytes).putInt(bytes.size-4,CRC32().apply { update(bytes,0,bytes.size-4) }.value.toInt())
    }
    val funded=Sandbox(7).encode()
    ByteBuffer.wrap(funded).putInt(41,1).putInt(49,2); crc(funded)
    val pick=Sandbox.decode(funded)
    check(pick.craftMossboundPick() && !pick.craftMossboundPick())
    check(pick.count(Tile.MOSS)==0 && pick.count(Tile.STONE)==0)
    check(pick.requiredMiningTicks(Tile.EARTH)==3 && world.requiredMiningTicks(Tile.EARTH)==5)
    check(pick.workMine(0,target)==MineResult.WORKING)
    val newest=pick.encode(); val restored=Sandbox.decode(newest)
    check(restored.ownsMossboundPick && restored.miningProgress==0)
    check(newest.contentEquals(restored.encode()))
    val old=newest.copyOf(newest.size-1)
    ByteBuffer.wrap(old).putInt(4,2); crc(old)
    val migrated=Sandbox.decode(old)
    check(!migrated.ownsMossboundPick && migrated.clockTicks==restored.clockTicks)
    val malformed=newest.copyOf()
    malformed[malformed.size-5]=2; crc(malformed)
    check(runCatching { Sandbox.decode(malformed) }.exceptionOrNull() is IllegalArgumentException)
    println("Mining: tick budget, reach, no banking, pick crafting, all save versions and invalid tool flag passed")
}
