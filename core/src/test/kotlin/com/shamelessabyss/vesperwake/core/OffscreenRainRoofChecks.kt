package com.shamelessabyss.vesperwake.core

import kotlin.math.floor
import kotlin.math.hypot

fun checkOffscreenRainRoof() {
    val world=Sandbox.begin(6)
    repeat(25) { world.tick() }
    fun raster(g:Sandbox,left:Int,top:Int,columns:Int,rows:Int)=
        IntArray(columns*rows) { i->g.tile(left+i%columns,top+i/columns).ordinal }
    fun scene(g:Sandbox):Pair<RasterIndex,RasterIndex> {
        val cells=raster(g,-1,6,4,4)
        return RasterIndex.build(cells,4,4) to RasterIndex.build(cells,4,4,g,-1,6)
    }
    val shelter=RainShelterProbe()
    val before=scene(world)
    check(!shelter.sheltered(world,0,6))
    check(before.first.rainReaches(1,0) && before.second.rainReachesFromSky(1,0))
    val moss=ToolRay.Cell(floor(world.x).toInt(),8)
    check(ToolRay.trace(world.x,world.y,0.0,1.0,1.0,world::tile).mine==moss)
    check(world.workMine(moss.x,moss.y)==MineResult.MINED)
    val roof=ToolRay.Cell(0,5)
    val dx=roof.x+.5-world.x
    val dy=roof.y+.5-world.y
    val strength=(hypot(dx,dy)-ToolRay.MIN_RANGE)/(ToolRay.MAX_RANGE-ToolRay.MIN_RANGE)
    check(strength in 0.0..1.0 && ToolRay.trace(world.x,world.y,dx,dy,strength,world::tile).build==roof)
    check(world.place(roof.x,roof.y,Tile.MOSS))
    check(world.tile(0,6)==Tile.AIR && world.tile(0,5)==Tile.MOSS)
    val covered=scene(world)
    check(covered.first.rainReaches(1,0) && !covered.second.rainReachesFromSky(1,0))
    check(covered.second.rainReachesFromSky(2,0))
    check(shelter.sheltered(world,0,6) && !shelter.sheltered(world,1,6))
    check(Moonwake.from(world.dayPhase,Weather.RAIN,shelter.sheltered(world,0,6))==Moonwake.UNDER_STONE)
    val saved=world.encode()
    val restored=Sandbox.decode(saved)
    check(!scene(restored).second.rainReachesFromSky(1,0))
    check(shelter.sheltered(restored,0,6))
    check(ToolRay.trace(restored.x,restored.y,dx,dy,1.0,restored::tile).mine==roof)
    check(restored.workMine(roof.x,roof.y)==MineResult.MINED && scene(restored).second.rainReachesFromSky(1,0))
    check(!shelter.sheltered(restored,0,6) && shelter.sheltered(world,0,6))
    check(world.encode().contentEquals(saved))
    val natural=Sandbox.begin(-117)
    val cave=raster(natural,3,18,3,4)
    check(natural.tile(3,18)==Tile.AIR && natural.tile(3,16)==Tile.STONE)
    check(RasterIndex.build(cave,3,4).rainReaches(0,0))
    check(!RasterIndex.build(cave,3,4,natural,3,18).rainReachesFromSky(0,0))
    check(shelter.sheltered(natural,3,18))

    val variants=listOf(world,restored,natural)+(-16L..16L).map(Sandbox::begin)
    var cellsChecked=0
    for(g in variants) for(left in listOf(-999999,-123,-1,21,999996))
        for(top in listOf(-98,-96,-50,5,7,16,18,100,124)) {
            val columns=8
            val rows=6
            val checked=RasterIndex.build(raster(g,left,top,columns,rows),columns,rows,g,left,top)
            for(c in 0 until columns) for(r in 0 until rows) {
                val x=left+c
                val y=top+r
                val goal=g.tile(x,y)==Tile.AIR && (minOf(-96,top) until y).all { g.tile(x,it)==Tile.AIR }
                check(checked.rainReachesFromSky(c,r)==goal) { "seed=${g.seed} x=$x y=$y" }
                cellsChecked++
            }
        }
    println("OFFSCREEN_RAIN_ROOF_PASS: earned offscreen roof and natural cave, removal/reopen, $cellsChecked cells matched exact sky oracle")
}
