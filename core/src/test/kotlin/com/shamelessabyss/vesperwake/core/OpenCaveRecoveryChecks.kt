package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

/** One bounded seed-specific recovery, not a general cave escape guarantee. */
fun checkOpenCaveRecovery() {
    val world=Sandbox.begin(-117L)
    fun footing(w:Sandbox)=floor(w.y+.76).toInt()
    val column=3
    repeat(40) { world.tick() }
    check(floor(world.x).toInt()==column && footing(world)==9)
    fun mine(cell:ToolRay.Cell,material:Tile,vertical:Boolean) {
        check(world.tile(cell.x,cell.y)==material)
        val effort=world.requiredMiningTicks(material)
        check(effort>0)
        repeat(effort) { i ->
            world.tick()
            val aimX=if(vertical) 0.0 else cell.x+.5-world.x
            val aimY=if(vertical) 1.0 else cell.y+.5-world.y
            check(ToolRay.trace(world.x,world.y,aimX,aimY,1.0,world::tile).mine==cell)
            check(world.workMine(cell.x,cell.y)==if(i+1==effort) MineResult.MINED else MineResult.WORKING)
        }
        check(world.tile(cell.x,cell.y)==Tile.AIR)
    }
    for(y in 9..16) {
        val material=when(y) { 9->Tile.MOSS; in 10..13->Tile.EARTH; else->Tile.STONE }
        mine(ToolRay.Cell(column,y),material,vertical=true)
        repeat(45) { world.tick() }
    }
    check(footing(world)==22 && world.clockTicks==466L)
    check(world.count(Tile.STONE)==3 && world.count(Tile.EARTH)==4 && world.count(Tile.MOSS)==1)
    val strengths=doubleArrayOf(.2,.4,.6,.8,1.0)
    fun raise(w:Sandbox):Boolean {
        val row=footing(w)
        val oldY=w.y
        val material=listOf(Tile.STONE,Tile.EARTH,Tile.MOSS).firstOrNull { w.count(it)>0 } ?: return false
        var placed=false
        repeat(28) { i ->
            w.tick(Input(jump=i==0))
            if(!placed) for(strength in strengths) {
                val cell=ToolRay.trace(w.x,w.y,0.0,1.0,strength,w::tile).build
                if(cell==ToolRay.Cell(column,row-1) && w.tile(column,row)!=Tile.AIR &&
                    w.place(column,row-1,material)) { placed=true; break }
            }
        }
        repeat(35) { w.tick() }
        check(placed && w.y in (oldY-1.1)..(oldY-.9))
        return placed
    }
    val short=Sandbox.decode(world.encode())
    repeat(8) { check(raise(short)) }
    check(!raise(short) && footing(short)==14)
    var apex=short.y
    repeat(40) { i -> short.tick(Input(jump=i==0)); apex=minOf(apex,short.y) }
    check(apex in 10.9..11.2 && footing(short)==14)
    for(cell in listOf(ToolRay.Cell(1,21),ToolRay.Cell(0,21),ToolRay.Cell(0,20))) {
        mine(cell,Tile.STONE,vertical=false)
        check(footing(world)==22)
    }
    check(world.count(Tile.STONE)==6)
    repeat(11) { check(raise(world)) }
    check(footing(world)==11 && !raise(world))
    repeat(9) { world.tick(Input(jump=it==0)) }
    repeat(11) { world.tick(Input(move=1)) }
    repeat(35) { world.tick() }
    check(floor(world.x).toInt()==4 && world.y<9 && world.tile(4,9)==Tile.MOSS && world.clockTicks==1259L)
    println("Open cave return: seed -117, stock-only apex y=$apex; three wall stones enabled earned surface return at tick ${world.clockTicks}")
}
