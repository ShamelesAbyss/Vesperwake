package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

/** Earn a Pilot Cut in a natural shaft; the result stays traversable after reopening. */
fun checkEarnedPilotCut() {
    val world=Sandbox.begin(-117L)
    fun footing()=floor(world.y+.76).toInt()
    repeat(40) { world.tick() }
    check(world.x==3.5 && footing()==9 && !world.ownsMossboundPick)
    fun mine(cell:ToolRay.Cell,kind:Tile,vertical:Boolean=false) {
        check(world.tile(cell.x,cell.y)==kind)
        val work=world.requiredMiningTicks(kind)
        repeat(work) { step ->
            world.tick()
            val dx=if(vertical) 0.0 else cell.x+.5-world.x
            val dy=if(vertical) 1.0 else cell.y+.5-world.y
            check(ToolRay.trace(world.x,world.y,dx,dy,1.0,world::tile).mine==cell)
            check(world.workMine(cell.x,cell.y)==if(step+1==work) MineResult.MINED else MineResult.WORKING)
        }
        check(world.tile(cell.x,cell.y)==Tile.AIR)
    }
    mine(ToolRay.Cell(4,9),Tile.MOSS)
    for(y in 9..16) {
        mine(ToolRay.Cell(3,y),when(y) { 9->Tile.MOSS; in 10..13->Tile.EARTH; else->Tile.STONE },true)
        repeat(45) { world.tick() }
    }
    check(footing()==22 && world.count(Tile.MOSS)==2 && world.count(Tile.STONE)==3)
    val target=ToolRay.Cell(1,21)
    fun face()=ToolRay.trace(world.x,world.y,-1.0,0.0,1.0,world::tile).mine
    check(face()==target)
    val noPick=world.encode()
    check(!world.pilotCut(target.x,target.y,-1) && world.encode().contentEquals(noPick))
    check(world.craftMossboundPick() && world.count(Tile.MOSS)==1 && world.count(Tile.STONE)==1)
    val beforeRoof=world.encode()
    val roofEpoch=world.terrainEpoch
    check(!world.pilotCut(target.x,target.y,-1) && world.encode().contentEquals(beforeRoof) && world.terrainEpoch==roofEpoch)
    mine(ToolRay.Cell(0,20),Tile.STONE)
    check(face()==target && world.count(Tile.STONE)==2)
    val epoch=world.terrainEpoch
    check(world.pilotCut(target.x,target.y,-1) && world.terrainEpoch==epoch+1)
    check(world.count(Tile.MOSS)==0 && world.count(Tile.STONE)==4 && world.count(Tile.EARTH)==4)
    check(world.tile(1,21)==Tile.AIR && world.tile(0,21)==Tile.AIR)
    check(world.tile(1,22)==Tile.STONE && world.tile(0,22)==Tile.STONE)
    val bore=world.encode()
    check(!world.pilotCut(target.x,target.y,-1) && world.encode().contentEquals(bore))
    val restored=Sandbox.decode(bore)
    check(restored.encode().contentEquals(bore))
    repeat(28) { world.tick(Input(move=-1)); restored.tick(Input(move=-1)) }
    check(world.x<1.0 && world.x>.28 && footing()==22 && restored.encode().contentEquals(world.encode()))
    println("EARNED_PILOT_CUT_PASS: seed -117, refused unowned and blocked cuts, one Moss for two Stone, walked reopened bore at tick ${world.clockTicks}")
}
