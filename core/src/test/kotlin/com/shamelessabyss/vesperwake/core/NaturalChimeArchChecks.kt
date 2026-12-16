package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot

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

    val encounter=GlassbackEncounter()
    fun travelTo(goalX:Double,limit:Int) {
        var jumpAgain=false
        var steps=0
        while(abs(world.x-goalX)>.000001 && steps++<limit) {
            val previous=world.x
            world.tick(Input(jump=jumpAgain,moveAxis=((goalX-previous)/.11).coerceIn(-1.0,1.0)))
            jumpAgain=!jumpAgain && abs(world.x-previous)<1e-8
        }
        repeat(20) { world.tick() }
        check(abs(world.x-goalX)<.000001)
    }
    travelTo(193.5,40)
    fun foot()=floor(world.y+.76).toInt()
    fun raiseScaffold() {
        val row=foot()
        val wanted=ToolRay.Cell(193,row-1)
        val material=if(world.count(Tile.EARTH)>0) Tile.EARTH else Tile.STONE
        check(world.count(material)>0)
        var done=false
        repeat(28) { step ->
            world.tick(Input(jump=step==0))
            if(!done) for(strength in listOf(.2,.4,.6,.8,1.0)) {
                if(ToolRay.trace(world.x,world.y,0.0,1.0,strength,world::tile).build==wanted &&
                    world.tile(193,row)!=Tile.AIR && world.place(wanted.x,wanted.y,material)) {
                    done=true
                    break
                }
            }
        }
        repeat(35) { world.tick() }
        check(done && foot()==row-1) { "Scaffold row=$row pose=${world.y}" }
    }
    fun mineAt(cell:ToolRay.Cell,kind:Tile) {
        check(world.tile(cell.x,cell.y)==kind && !world.isPlacedLumen(cell.x,cell.y))
        val work=world.requiredMiningTicks(kind)
        repeat(work) { step ->
            world.tick()
            val hit=ToolRay.trace(world.x,world.y,cell.x+.5-world.x,cell.y+.5-world.y,1.0,world::tile).mine
            check(hit==cell)
            check(world.workMine(cell.x,cell.y)==if(step+1==work) MineResult.MINED else MineResult.WORKING)
        }
    }
    check(foot()==14)
    repeat(3) { raiseScaffold() }
    check(foot()==11)
    mineAt(ToolRay.Cell(194,10),Tile.STONE)
    mineAt(ToolRay.Cell(194,9),Tile.LUMEN)
    check(world.landmarkAt(arch.x,arch.y)==arch && world.count(Tile.LUMEN)==1)
    repeat(5) { raiseScaffold() }
    check(foot()==6 && world.count(Tile.STONE)==1 && world.count(Tile.MOSS)==1)
    repeat(9) { world.tick(Input(jump=it==0)) }
    repeat(10) { world.tick(Input(move=-1)) }
    repeat(35) { world.tick() }
    check(world.x<193.0 && foot()==world.groundDatum(floor(world.x).toInt()))
    travelTo(94.4,1600)

    val camp=ToolRay.Cell(92,5)
    val lamp=ToolRay.Cell(92,4)
    fun buildAim(cell:ToolRay.Cell):ToolRay.Cell? {
        val dx=cell.x+.5-world.x
        val dy=cell.y+.5-world.y
        val strength=(hypot(dx,dy)-ToolRay.MIN_RANGE)/(ToolRay.MAX_RANGE-ToolRay.MIN_RANGE)
        check(strength in 0.0..1.0)
        return ToolRay.trace(world.x,world.y,dx,dy,strength,world::tile).build
    }
    check(RegionClimate.at(camp.x)==Biome.LANTERNFEN && RegionClimate.at(camp.x+1)==Biome.LANTERNFEN)
    check(buildAim(camp)==camp && world.buildCamp(camp.x,camp.y))
    check(buildAim(lamp)==null)
    world.tick(Input(jump=true))
    check(buildAim(lamp)==lamp && world.place(lamp.x,lamp.y,Tile.LUMEN))
    repeat(40) { world.tick() }
    val face=ToolRay.trace(world.x,world.y,camp.x+1.5-world.x,camp.y+.5-world.y,1.0,world::tile).mine
    check(face==ToolRay.Cell(93,5))

    // Match the deliberate quiet Rest gate: safe at full Resolve, without a heal.
    val animals=Wildlife.nearby(world)
    check(encounter.canPauseAtCamp(world,camp.x,camp.y,animals))
    val beforeRest=world.encode()
    check(!encounter.restAtCamp(world,camp.x,camp.y,animals))
    check(journal.recordCampRest(world,camp.x,camp.y) && journal.complete)
    check(!journal.recordCampRest(world,camp.x,camp.y) && world.encode().contentEquals(beforeRest))
    check(journal.page.observed==TwoLightsChallenge.COMPLETE)
    val restored=Sandbox.decode(beforeRest)
    check(restored.landmarkAt(arch.x,arch.y)==arch)
    check(restored.landmarkAt(camp.x,camp.y)?.kind==LandmarkKind.LANTERN_PERCH)
    check(restored.encode().contentEquals(beforeRest) && !TwoLightsChallenge().complete)
    println("EARNED_TWO_LIGHTS_PASS: seed -8, ${world.clockTicks} active ticks, intact Chime Arch and Fen perch, exact save readback")
}
