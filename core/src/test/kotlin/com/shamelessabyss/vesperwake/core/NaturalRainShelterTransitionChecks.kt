package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot

/** Earn a roof, cross sheltered and open air within one rain episode, then reopen both states. */
fun checkNaturalRainShelterTransition() {
    val world=Sandbox.begin(6L)
    val exposure=RainShelterProbe()
    val survey=RainShelterSurvey()
    fun current(g:Sandbox)=survey.statusAt(g,floor(g.x).toInt(),floor(g.y).toInt())
    fun grade(g:Sandbox):RainShelterStatus {
        val x=floor(g.x).toInt()
        val y=floor(g.y).toInt()
        val weather=g.weatherAt(x)
        val sheltered=weather==Weather.RAIN && exposure.sheltered(g,x,y)
        survey.record(g,x,y,weather,sheltered)
        check(survey.statusAt(g,x+1,y)==RainShelterStatus.NOT_READY)
        check(survey.statusAt(g,x,y-1)==RainShelterStatus.NOT_READY)
        return current(g)
    }
    check(current(world)==RainShelterStatus.NOT_READY)
    repeat(25) { world.tick() }
    val moss=ToolRay.Cell(floor(world.x).toInt(),8)
    check(ToolRay.trace(world.x,world.y,0.0,1.0,1.0,world::tile).mine==moss)
    check(world.workMine(moss.x,moss.y)==MineResult.MINED)
    val roof=ToolRay.Cell(-1,5)
    val dx=-.5-world.x
    val dy=5.5-world.y
    val reach=(hypot(dx,dy)-ToolRay.MIN_RANGE)/(ToolRay.MAX_RANGE-ToolRay.MIN_RANGE)
    check(reach in 0.0..1.0 && ToolRay.trace(world.x,world.y,dx,dy,reach,world::tile).build==roof)
    check(world.place(roof.x,roof.y,Tile.MOSS))

    fun moveTo(goal:Double,limit:Int) {
        var steps=0
        var hop=false
        while(abs(world.x-goal)>.000001 && steps++<limit) {
            val old=world.x
            world.tick(Input(jump=hop,moveAxis=((goal-old)/.11).coerceIn(-1.0,1.0)))
            hop=!hop && abs(old-world.x)<1e-8
        }
        repeat(20) { world.tick() }
        check(abs(world.x-goal)<.000001)
    }
    fun open(g:Sandbox):Boolean {
        val x=floor(g.x).toInt()
        val y=floor(g.y).toInt()
        check(g.tile(x,y)==Tile.AIR)
        val oracle=(-96 until y).all { g.tile(x,it)==Tile.AIR }
        check(exposure.sheltered(g,x,y)==!oracle)
        return oracle
    }
    moveTo(-.5,100)
    check(!open(world) && floor(world.x).toInt()==-1)
    val weatherLimit=world.clockTicks+8*Sandbox.WEATHER_TICKS
    while(world.weatherAt(-1)!=Weather.RAIN && world.clockTicks<weatherLimit) world.tick()
    check(world.weatherAt(-1)==Weather.RAIN)
    val first=world.clockTicks
    val episode=first/Sandbox.WEATHER_TICKS
    val epoch=world.terrainEpoch
    check(grade(world)==RainShelterStatus.WET_COVERED)
    val covered=world.encode()
    val coveredCopy=Sandbox.decode(covered)
    check(current(coveredCopy)==RainShelterStatus.NOT_READY)
    check(!open(coveredCopy) && coveredCopy.weatherAt(-1)==Weather.RAIN && coveredCopy.encode().contentEquals(covered))
    moveTo(-1.5,50)
    check(current(world)==RainShelterStatus.NOT_READY && grade(world)==RainShelterStatus.WET_EXPOSED)
    check(open(world) && world.terrainEpoch==epoch && world.weatherAt(-2)==Weather.RAIN &&
        world.clockTicks/Sandbox.WEATHER_TICKS==episode)
    moveTo(-.5,50)
    check(!open(world) && world.terrainEpoch==epoch && world.clockTicks/Sandbox.WEATHER_TICKS==episode)
    check(grade(world)==RainShelterStatus.WET_COVERED)
    val before=world.clockTicks
    check(ToolRay.trace(world.x,world.y,0.0,-1.0,1.0,world::tile).mine==roof)
    check(world.workMine(roof.x,roof.y)==MineResult.MINED)
    check(open(world) && world.terrainEpoch==epoch+1 && world.clockTicks==before &&
        world.weatherAt(-1)==Weather.RAIN && world.clockTicks/Sandbox.WEATHER_TICKS==episode)
    check(current(world)==RainShelterStatus.NOT_READY && grade(world)==RainShelterStatus.WET_EXPOSED)
    val openBytes=world.encode()
    val openCopy=Sandbox.decode(openBytes)
    check(openCopy.terrainEpoch==coveredCopy.terrainEpoch && open(openCopy) && !open(coveredCopy) &&
        openCopy.encode().contentEquals(openBytes))
    val end=world.clockTicks+8*Sandbox.WEATHER_TICKS
    while(world.weatherAt(-1)!=Weather.CLEAR && world.clockTicks<end) world.tick()
    check(world.weatherAt(-1)==Weather.CLEAR && open(world))
    check(current(world)==RainShelterStatus.NOT_READY && grade(world)==RainShelterStatus.DRY_REGION)
    world.tick()
    check(current(world)==RainShelterStatus.NOT_READY) // Same cell/epoch, next tick.
    println("NATURAL_RAIN_SHELTER_PASS seed 6 under roof at $first, stepped out and back within episode $episode, roof removed at $before")
    println("RAIN_SHELTER_SURVEY_PASS seed 6 roof/open/roof removed same tick/dry, stale world/cell/epoch/tick denied")

}

