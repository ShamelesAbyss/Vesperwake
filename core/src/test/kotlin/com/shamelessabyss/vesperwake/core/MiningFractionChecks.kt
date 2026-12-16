package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

fun checkMiningFractionAt() {
    val world=Sandbox.begin(6)
    repeat(9){world.tick(Input(1))}
    val col=floor(world.x).toInt()
    for(row in 8..12) {
        val duration=world.requiredMiningTicks(world.tile(col,row))
        repeat(duration){i->
            world.tick()
            check(ToolRay.trace(world.x,world.y,0.0,1.0,1.0,world::tile).mine==ToolRay.Cell(col,row))
            check(world.workMine(col,row)==if(i+1==duration) MineResult.MINED else MineResult.WORKING)
        }
    }
    repeat(32){world.tick()}
    val stone=checkNotNull(ToolRay.trace(world.x,world.y,0.0,1.0,1.0,world::tile).mine)
    check(stone==ToolRay.Cell(-2,13) && world.tile(stone.x,stone.y)==Tile.STONE)
    repeat(10) {
        check(world.workMine(stone.x,stone.y)==MineResult.WORKING)
        world.tick()
    }
    val earth=listOf(-.4,0.0,.2,.45).mapNotNull{dy->ToolRay.trace(world.x,world.y,-1.0,dy,1.0,world::tile).mine}
        .first {it!=stone && world.tile(it.x,it.y)==Tile.EARTH}
    check(earth==ToolRay.Cell(-3,12))
    val need=world.requiredMiningTicks(world.tile(earth.x,earth.y))
    val before=world.encode(); val epoch=world.terrainEpoch; val earthStock=world.count(Tile.EARTH)
    check(world.miningProgress.toFloat()/need==2f) // Original compute on a fresh reticle.
    check(world.miningFractionAt(stone.x,stone.y)==10f/15f)
    check(world.miningFractionAt(earth.x,earth.y)==0f)
    check(world.workMine(earth.x,earth.y)==MineResult.WORKING && world.miningProgress==1)
    check(world.miningFractionAt(stone.x,stone.y)==0f && world.miningFractionAt(earth.x,earth.y)==1f/5f)
    check(world.count(Tile.EARTH)==earthStock && world.terrainEpoch==epoch && before.contentEquals(world.encode()))
    repeat(2){world.tick()}
    check(world.miningFractionAt(earth.x,earth.y)==0f)
    println("Mining fraction seed6: old formula 200%, correct fresh target 0 then 20%; byte-neutral mining preview")
}
