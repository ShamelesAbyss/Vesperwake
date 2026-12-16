package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

/** Reach the original arch from spawn without removing its structural shoulders. */
fun checkNaturalChimeArch() {
    val world=Sandbox.begin(-8L)
    val arch=FieldLandmark(195,11,LandmarkKind.CHIME_ARCH)
    val journal=TwoLightsChallenge()
    check(world.clockTicks==0L && world.x==4.5)
    check(world.landmarkAt(arch.x,arch.y)==arch && !journal.samplePosition(world))
    val goal=193.5
    var jump=false
    repeat(20) { world.tick() }
    var travel=0
    while(abs(world.x-goal)>.000001 && travel++<2400) {
        val previous=world.x
        world.tick(Input(jump=jump,moveAxis=((goal-previous)/.11).coerceIn(-1.0,1.0)))
        jump=!jump && abs(world.x-previous)<1e-8
    }
    repeat(25) { world.tick() }
    check(abs(world.x-goal)<.000001 && !journal.chimeArchReached)
    val layers=listOf(4 to Tile.MOSS,5 to Tile.EARTH,6 to Tile.EARTH,7 to Tile.EARTH,8 to Tile.EARTH,
        9 to Tile.STONE,10 to Tile.STONE,11 to Tile.STONE,13 to Tile.STONE)
    for((y,material) in layers) {
        val cell=ToolRay.Cell(193,y)
        check(world.tile(cell.x,cell.y)==material)
        val work=world.requiredMiningTicks(material)
        repeat(work) { tick ->
            world.tick()
            check(ToolRay.trace(world.x,world.y,0.0,1.0,1.0,world::tile).mine==cell)
            check(world.workMine(cell.x,cell.y)==if(tick+1==work) MineResult.MINED else MineResult.WORKING)
        }
        repeat(35) { world.tick() }
        check(!journal.samplePosition(world))
    }
    check(world.tile(195,11)==Tile.LUMEN && !world.isPlacedLumen(195,11))
    check(world.tile(194,11)==Tile.STONE && world.tile(196,11)==Tile.STONE)
    check(world.tile(194,14)==Tile.STONE && world.tile(195,14)==Tile.STONE)
    check(world.count(Tile.MOSS)==1 && world.count(Tile.EARTH)==4 && world.count(Tile.STONE)==4 && world.count(Tile.LUMEN)==0)
    var routeSteps=0
    while(!journal.chimeArchReached && routeSteps++<24) {
        world.tick(Input(1))
        journal.samplePosition(world)
    }
    check(journal.chimeArchReached && !journal.complete)
    check(!journal.samplePosition(world) && world.landmarkAt(arch.x,arch.y)==arch)
    val raw=world.encode()
    val atArch=Sandbox.decode(raw)
    check(atArch.encode().contentEquals(raw) && TwoLightsChallenge().samplePosition(atArch))
    println("NATURAL_CHIME_ARCH_PASS: seed -8, real bypass and intact arch at tick ${world.clockTicks}")
}
