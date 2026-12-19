package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

fun checkMiningChipBurst() {
    val w=Sandbox.begin(6)
    repeat(25){w.tick()}
    val x=floor(w.x).toInt()
    val moss=ToolRay.Cell(x,8)
    val commitScope=12L
    val mineMode=3L
    fun chip(cell:ToolRay.Cell,tile:Tile,result:MineResult)=MiningChipBurst.read(
        cell.x,cell.y,tile,result,w.clockTicks,commitScope,mineMode)
    fun audit(burst:MiningChipBurst) {
        val bytes=w.encode()
        val tick=w.clockTicks
        check(burst.ageAt(tick,commitScope,mineMode)==0)
        check(burst.ageAt(tick,commitScope,mineMode)==0) // Duplicate draw is one immutable receipt.
        check(burst.ageAt(tick+15,commitScope,mineMode)==15)
        check(burst.ageAt(tick+16,commitScope,mineMode)==null)
        check(burst.ageAt(tick-1,commitScope,mineMode)==null)
        check(burst.ageAt(tick,commitScope+1,mineMode)==null && burst.ageAt(tick,commitScope,mineMode+1)==null)
        check(burst.ageAt(tick,-1,mineMode)==null && burst.ageAt(tick,commitScope,-1)==null)
        check(w.encode().contentEquals(bytes))
    }
    val materials = listOf(Tile.EARTH, Tile.MOSS, Tile.STONE, Tile.LUMEN)
    val profiles = materials.mapNotNull { MiningChipEffect.profile(it) }
    check(profiles.size == materials.size)
    check(profiles.map { it.shape }.distinct().size == materials.size)
    check(profiles.map { it.birthAge(1) }.distinct().size == materials.size)
    for (profile in profiles) for (index in 0 until profile.particleCount) {
        val birth = profile.birthAge(index)
        check(birth >= 0f && birth < MiningChipBurst.DURATION_TICKS.toFloat())
        check(profile.isActive(index, birth) && !profile.isActive(index, 16f))
        for (time in listOf(0f, .25f, .5f, .75f, 1f)) {
            val random = ((index * 29 + 41) % 101) / 100f
            val dx = profile.offsetX(index, random, time)
            val dy = profile.offsetY(index, random, time)
            val width = profile.width(index, random, time)
            check(dx.isFinite() && dx in -.75f.. .75f)
            check(dy.isFinite() && dy in -1.1f..1.1f)
            check(width.isFinite() && width > 0f && width < .2f)
            check(dx == profile.offsetX(index, random, time) && dy == profile.offsetY(index, random, time))
        }
        check(profile.offsetX(index, Float.NaN, Float.POSITIVE_INFINITY).isFinite())
        check(profile.offsetY(index, Float.NEGATIVE_INFINITY, Float.NaN).isFinite())
    }
    check(MiningChipEffect.profile(Tile.AIR) == null && MiningChipEffect.profile(Tile.BEDROCK) == null)
    check(MiningChipEffect.profile(Tile.EARTH)?.particleCount == 4)
    check(MiningChipEffect.profile(Tile.MOSS)?.particleCount == 6)
    check(MiningChipEffect.profile(Tile.STONE)?.particleCount == 4)
    check(MiningChipEffect.profile(Tile.LUMEN)?.particleCount == 6)

    check(ToolRay.trace(w.x,w.y,0.0,1.0,1.0,w::tile).mine==moss && w.tile(x,8)==Tile.MOSS)
    val mossResult=w.workMine(x,8)
    check(mossResult==MineResult.MINED && w.count(Tile.MOSS)==1)
    audit(checkNotNull(chip(moss,Tile.MOSS,mossResult)))
    val duplicate=w.workMine(x,8)
    check(duplicate!=MineResult.MINED && chip(moss,Tile.MOSS,duplicate)==null)

    val earth=ToolRay.Cell(x,9)
    val required=w.requiredMiningTicks(Tile.EARTH)
    repeat(required) { i ->
        w.tick()
        check(ToolRay.trace(w.x,w.y,0.0,1.0,1.0,w::tile).mine==earth)
        val result=w.workMine(x,9)
        val burst=chip(earth,Tile.EARTH,result)
        if(i+1==required) {
            check(result==MineResult.MINED && w.count(Tile.EARTH)==1)
            audit(checkNotNull(burst))
        } else check(result==MineResult.WORKING && burst==null)
    }
    for(tile in Tile.entries) for(result in MineResult.entries) {
        val shown=chip(earth,tile,result)
        check((shown!=null)==(result==MineResult.MINED && tile!=Tile.AIR && tile!=Tile.BEDROCK))
    }
    for((badX,badY) in listOf(Int.MIN_VALUE to 0,Int.MAX_VALUE to 0,-1_000_000 to 8,
        1_000_000 to 8,0 to Int.MIN_VALUE,0 to Int.MAX_VALUE,0 to -97,0 to 128)) {
        check(MiningChipBurst.read(badX,badY,Tile.EARTH,MineResult.MINED,2,0,0)==null)
    }
    check(MiningChipBurst.read(0,0,Tile.EARTH,MineResult.MINED,-1,0,0)==null)
    check(MiningChipBurst.read(0,0,Tile.EARTH,MineResult.MINED,2,-1,0)==null)
    check(MiningChipBurst.read(0,0,Tile.EARTH,MineResult.MINED,2,0,-1)==null)
    val finalBirth=Long.MAX_VALUE-MiningChipBurst.DURATION_TICKS
    val last=checkNotNull(MiningChipBurst.read(0,0,Tile.LUMEN,MineResult.MINED,finalBirth,0,0))
    check(last.ageAt(finalBirth,0,0)==0 && last.ageAt(Long.MAX_VALUE-1,0,0)==15)
    check(last.ageAt(Long.MAX_VALUE,0,0)==null && last.ageAt(Long.MIN_VALUE,0,0)==null)
    check(MiningChipBurst.read(0,0,Tile.LUMEN,MineResult.MINED,finalBirth+1,0,0)==null)
    println("MINING_CHIP_BURST_PASS: earned Moss/Earth, material profiles/cadence/finite motion, work/refusal/duplicate/age/scope/bounds, byte-neutral reads")
}
fun main()=checkMiningChipBurst()
