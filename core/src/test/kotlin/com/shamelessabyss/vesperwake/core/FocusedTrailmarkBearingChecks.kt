package com.shamelessabyss.vesperwake.core
import kotlin.math.floor

fun checkFocusedTrailmarkBearing() {
    val world=Sandbox.begin(2L)
    repeat(20){world.tick()}
    val marks=Trailmarks()
    val here=checkNotNull(marks.place(world))
    check(here.x==0 && marks.focusedBearing(world)==null)
    check(world.workMine(-2,world.groundDatum(-2))==MineResult.MINED)
    repeat(27){world.tick(Input(move=1))}
    val chosen=checkNotNull(marks.place(world))
    check(chosen.x==3 && chosen.y==here.y)
    check(marks.focus(here.id))
    check(marks.focusedBearing(world)==TrailmarkBearing(here.id,-3,0))
    repeat(27){world.tick(Input(move=-1))}
    check(marks.focus(chosen.id))
    check(marks.focusedBearing(world)==TrailmarkBearing(chosen.id,3,0))
    check(marks.route(world)==TrailRoute(chosen,3,1))
    check(world.place(2,here.y,Tile.MOSS))
    check(marks.route(world)==null && marks.focusedId==chosen.id)
    val before=world.encode()
    val epoch=world.terrainEpoch
    val blocked=marks.focusedBearing(world)
    check(blocked==TrailmarkBearing(chosen.id,3,0) && marks.focusedBearing(world)===blocked)
    check(!marks.focus(Int.MAX_VALUE) && marks.focusedBearing(world)===blocked)
    check(world.encode().contentEquals(before) && world.terrainEpoch==epoch)
    check(marks.focusedBearing(Sandbox.decode(before))==null)
    check(world.workMine(2,here.y)==MineResult.MINED && marks.route(world)!=null)
    // Actual jump changes depth, not the destination or horizontal side.
    repeat(6){world.tick(Input(jump=it==0))}
    val depth=chosen.y-floor(world.y).toInt()
    check(depth>0 && marks.route(world)==null)
    check(marks.focusedBearing(world)==TrailmarkBearing(chosen.id,3,depth))
    repeat(40){world.tick()}
    check(marks.focusedBearing(world)==TrailmarkBearing(chosen.id,3,0))
    // One committed terrain edit invalidates marked footing, even at the same observer tile.
    check(world.place(chosen.x,chosen.y,Tile.MOSS))
    check(marks.focusedId==chosen.id && marks.focusedBearing(world)==null)
    check(world.workMine(chosen.x,chosen.y)==MineResult.MINED)
    check(marks.focusedBearing(world)==TrailmarkBearing(chosen.id,3,0))
    check(marks.remove(chosen.id) && marks.focusedId==null && marks.focusedBearing(world)==null)
    check(marks.route(world)==TrailRoute(here,0,0))
    check(marks.focus(here.id) && marks.focusedBearing(world)==TrailmarkBearing(here.id,0,0))
    check(marks.focus(null) && marks.focusedBearing(world)==null)
    println("Focused mark displacement: seed2 wall, actual jump depth, live footing and cross-save refusal; no implicit fallback")
}

