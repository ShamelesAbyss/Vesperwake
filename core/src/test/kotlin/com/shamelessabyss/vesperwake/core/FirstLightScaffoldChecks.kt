package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

fun checkFirstLightScaffold() {
    val world=Sandbox.begin(FirstLightRoute.SEED)
    fun sample(w:Sandbox,t:Tile,want:FirstLightScaffold.Observation) {
        val bytes=w.encode(); val epoch=w.terrainEpoch
        val got=FirstLightScaffold.sample(w,t)
        check(got==FirstLightScaffold.Hint(want,t,w.clockTicks)) { "At ${w.x},${w.y}, got $got, expected $want" }
        check(w.encode().contentEquals(bytes) && epoch==w.terrainEpoch)
    }
    sample(Sandbox.begin(8),Tile.EARTH,FirstLightScaffold.Observation.OTHER_SEED)
    sample(world,Tile.AIR,FirstLightScaffold.Observation.SELECT_SUPPORT)
    sample(world,Tile.STONE,FirstLightScaffold.Observation.NO_STOCK)
    repeat(9){world.tick(Input(1))}
    val x=floor(world.x).toInt(); check(x==-2)
    for(row in 8..12){
        val material=if(row==8)Tile.MOSS else Tile.EARTH
        check(world.tile(x,row)==material)
        val effort=world.requiredMiningTicks(material)
        repeat(effort){i->
            world.tick()
            check(ToolRay.trace(world.x,world.y,0.0,1.0,1.0,world::tile).mine==ToolRay.Cell(x,row))
            check(world.workMine(x,row)==if(i==effort-1)MineResult.MINED else MineResult.WORKING)
        }
    }
    repeat(32){world.tick()}
    check(world.craft(Recipe.PRESS_STONE))
    val f=floor(world.y+.76).toInt()
    check(f==13 && world.count(Tile.EARTH)==2)
    sample(world,Tile.EARTH,FirstLightScaffold.Observation.ONE_STEP_WITNESS)
    sample(Sandbox.decode(world.encode()),Tile.EARTH,FirstLightScaffold.Observation.ONE_STEP_WITNESS)
    val airborne=Sandbox.decode(world.encode())
    airborne.tick(Input(jump=true))
    sample(airborne,Tile.EARTH,FirstLightScaffold.Observation.NOT_ON_FOOTING)
    val stalled=Sandbox.decode(world.encode())
    repeat(60){stalled.tick(Input(jump=true))}
    sample(stalled,Tile.EARTH,FirstLightScaffold.Observation.JUMP_NOT_OBSERVED)
    check(world.place(x,f-3,Tile.STONE))
    sample(world,Tile.EARTH,FirstLightScaffold.Observation.NO_LOCAL_WITNESS)
    println("First Light scaffold: real seed-six stock, one dry jump witness, roof obstruction, byte/tick/epoch neutral")
}
