package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

fun checkMiningCapacityRemedy() {
    val cap=Sandbox.MAX_EDITS
    fun advice(tile:Tile,earth:Int=0,moss:Int=0,stone:Int=0,lumen:Int=0,owned:Boolean=false)=
        MiningCapacityRemedy.read(BackpackCatalog.fromStock(earth,moss,stone,lumen,owned),tile)
    fun only(t:Tile)=MiningCapacityRemedy.Advice(t,null)
    check(advice(Tile.AIR,earth=cap)==null && advice(Tile.BEDROCK,earth=cap)==null)
    check(advice(Tile.EARTH,earth=cap-1)==null)
    check(advice(Tile.LUMEN,moss=3,stone=3,lumen=cap)==only(Tile.LUMEN))
    check(advice(Tile.EARTH,earth=cap,stone=cap)==only(Tile.EARTH))
    check(advice(Tile.MOSS,moss=cap,stone=3,lumen=cap,owned=true)==only(Tile.MOSS))
    check(advice(Tile.STONE,moss=cap,stone=cap,lumen=cap,owned=true)==only(Tile.STONE))
    check(advice(Tile.MOSS,moss=cap,stone=1,lumen=0)==only(Tile.MOSS))
    check(advice(Tile.MOSS,moss=cap,stone=1,lumen=1)==
        MiningCapacityRemedy.Advice(Tile.MOSS,BackpackCatalog.Plan.KINDLE_LUMEN))
    check(advice(Tile.STONE,moss=1,stone=cap,lumen=0)==
        MiningCapacityRemedy.Advice(Tile.STONE,BackpackCatalog.Plan.MOSSBOUND_PICK))
    val raw=Sandbox.begin(8).encode()
    val b=ByteBuffer.wrap(raw).putInt(45,cap).putInt(49,cap-1)
    b.putInt(raw.size-4,CRC32().apply{update(raw,0,raw.size-4)}.value.toInt())
    val world=Sandbox.decode(raw)
    val before=world.encode()
    val found=checkNotNull(MiningCapacityRemedy.read(BackpackCatalog.read(world),Tile.EARTH))
    check(found==MiningCapacityRemedy.Advice(Tile.EARTH,BackpackCatalog.Plan.PRESS_STONE))
    check(world.encode().contentEquals(before))
    val result=world.craftWithResult(checkNotNull(found.workshopPlan),1)
    check(result==CraftResult.Crafted(BackpackCatalog.Plan.PRESS_STONE,1))
    check(world.count(Tile.EARTH)==cap-2 && world.count(Tile.STONE)==cap)
    check(MiningCapacityRemedy.read(BackpackCatalog.read(world),Tile.EARTH)==null)
    println("Capacity advice: READY plan really consumes stock; Kindle and saturated Stone excluded; stale stock and byte-neutral read")
}
