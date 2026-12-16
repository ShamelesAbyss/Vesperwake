package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

fun checkNaturalBellBelow() {
    val world=Sandbox.begin(8L)
    check(floor(world.x).toInt()==0 && world.tile(0,10)==Tile.MOSS && world.clockTicks==0L)
    check(world.count(Tile.LUMEN)==0 && world.count(Tile.STONE)==0 && !world.ownsMossboundPick)
    repeat(20){world.tick()}
    fun extract(x:Int,y:Int,material:Tile,dx:Double,dy:Double) {
        val chosen=ToolRay.Cell(x,y)
        check(world.tile(x,y)==material)
        val count=world.requiredMiningTicks(material)
        repeat(count){i ->
            val ray=ToolRay.trace(world.x,world.y,dx,dy,1.0,world::tile)
            check(ray.mine==chosen) { "Natural seed 8 ray ${ray.mine}, expected $chosen at ${world.clockTicks}" }
            check(world.workMine(x,y)==if(i+1==count) MineResult.MINED else MineResult.WORKING)
            world.tick()
        }
        repeat(20){world.tick()}
    }
    extract(0,10,Tile.MOSS,0.0,1.0)
    for(y in 11..14) extract(0,y,Tile.EARTH,0.0,1.0)
    repeat(2){check(world.craft(Recipe.PRESS_STONE))}
    check(world.craftMossboundPick() && world.count(Tile.STONE)==0)
    extract(0,15,Tile.LUMEN,0.0,1.0)
    check(floor(world.y).toInt()==15 && world.count(Tile.LUMEN)==1)
    extract(1,15,Tile.STONE,1.0,0.0)
    extract(2,15,Tile.STONE,1.0,0.0)
    val ray=ToolRay.trace(world.x,world.y,1.0,0.0,1.0,world::tile)
    check(ray.build==ToolRay.Cell(2,15) && ray.mine==ToolRay.Cell(3,15))
    check(world.place(2,15,Tile.LUMEN) && world.isPlacedLumen(2,15) && world.count(Tile.LUMEN)==0)
    val persisted=Sandbox.decode(world.encode())
    check(persisted.isPlacedLumen(2,15) && persisted.count(Tile.LUMEN)==0)
    val fight=BellBelow()
    check(fight.begin(world,BellSite(1,15,2)))
    var guards=0
    repeat(270) {
        if(fight.active) {
            val guard=fight.view.guardWindow && fight.view.remaining==8L
            if(guard) guards++
            world.tick()
            val result=fight.tick(world,guard)
            check(result.focus==3 && result.state!=BellState.BLOCKED && result.state!=BellState.DODGED)
        }
    }
    check(guards==3 && fight.view.state==BellState.QUIET && fight.view.focus==3 && fight.view.resonance==0)
    check(world.isPlacedLumen(2,15) && world.count(Tile.LUMEN)==0 && world.count(Tile.STONE)==2)
    println("Bell Below natural route, seed 8: eight aimed extractions, three guards, 0 Focus lost, ${world.clockTicks} game ticks")
}
