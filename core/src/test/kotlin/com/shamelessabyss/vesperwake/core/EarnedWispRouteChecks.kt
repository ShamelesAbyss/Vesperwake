package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

/** Real seed-6 materials and natural ore, no edited stock or teleport in this route. */
fun checkEarnedWispRoute() {
    val world=Sandbox.begin(FirstLightRoute.SEED)
    repeat(9) { world.tick(Input(1)) }
    val shaft=floor(world.x).toInt()
    check(shaft==-2)
    for(row in 8..18) {
        val expected=when(row){8->Tile.MOSS; in 9..12->Tile.EARTH; in 13..17->Tile.STONE; else->Tile.LUMEN}
        check(world.tile(shaft,row)==expected)
        val work=world.requiredMiningTicks(expected)
        repeat(work){ tick->
            world.tick()
            check(ToolRay.trace(world.x,world.y,0.0,1.0,1.0,world::tile).mine==ToolRay.Cell(shaft,row))
            check(world.workMine(shaft,row)==if(tick+1==work) MineResult.MINED else MineResult.WORKING)
        }
    }
    repeat(48) { world.tick() }
    check(world.count(Tile.LUMEN)==1)
    val lane=LumenWisps()
    val worldBefore=world.encode(); val epoch=world.terrainEpoch
    check(!lane.launch(world,Double.NaN,0.0) && world.encode().contentEquals(worldBefore))
    check(lane.launch(world,0.0,-1.0) && world.count(Tile.LUMEN)==0)
    check(lane.list().single().settled==false && lane.emitters().isEmpty() && world.terrainEpoch==epoch)
    val paid=world.encode()
    check(Sandbox.decode(paid).count(Tile.LUMEN)==0 && LumenWisps().emitters().isEmpty())
    repeat(LumenWisps.FLIGHT_TICKS.toInt()){
        world.tick(); lane.step(world)
    }
    val source=lane.emitters().single()
    val light=CaveLightWindow(placedOnly=true)
    val baseline=light.sample(world,-8,0,17,28)
    val lit=light.sample(world,-8,0,17,28,lane.emitters())
    check(lit!==baseline && lit.at(source.x,source.y)==CaveLight.WISP)
    check(lit===light.sample(world,-8,0,17,28,lane.emitters()))
    check(world.tile(source.x+1,source.y)!=Tile.AIR && lit.at(source.x+1,source.y)==0)
    check(world.terrainEpoch==epoch)
    repeat(LumenWisps.LINGER_TICKS.toInt()){world.tick();lane.step(world)}
    check(lane.list().isEmpty() && lane.emitters().isEmpty() && world.count(Tile.LUMEN)==0)
    check(light.sample(world,-8,0,17,28,lane.emitters()).at(source.x,source.y)==baseline.at(source.x,source.y))
    println("Lumen Wisp earned route: actual seed-six ore spent once, flight unlit, AIR settlement, wall occlusion, expiry and reload")
}
