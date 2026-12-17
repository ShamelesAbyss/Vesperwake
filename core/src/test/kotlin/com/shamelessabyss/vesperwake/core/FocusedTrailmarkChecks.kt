package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

fun checkFocusedTrailmark() {
    val seed=(0L..511L).first { seed ->
        val w=Sandbox.begin(seed)
        w.x==.5 && (-3..4).all{w.groundDatum(it)==w.groundDatum(0)}
    }
    val w=Sandbox.begin(seed)
    repeat(20){w.tick()}
    val marks=Trailmarks()
    val here=checkNotNull(marks.place(w))
    check(here.x==0)
    val turf=w.groundDatum(-2)
    check(w.workMine(-2,turf)==MineResult.MINED)
    repeat(27){w.tick(Input(move=1))}
    val goal=checkNotNull(marks.place(w))
    check(goal.x==3 && goal.y==here.y)
    repeat(27){w.tick(Input(move=-1))}
    check(floor(w.x).toInt()==0)
    val saved=w.encode(); val epoch=w.terrainEpoch
    check(marks.route(w)==TrailRoute(here,0,0))
    check(marks.focus(goal.id) && marks.focusedId==goal.id)
    val route=marks.route(w)
    check(route==TrailRoute(goal,3,1) && marks.route(w)===route)
    check(!marks.focus(Int.MAX_VALUE) && marks.route(w)===route)
    check(w.encode().contentEquals(saved) && w.terrainEpoch==epoch)
    check(w.place(2,here.y,Tile.MOSS))
    check(marks.route(w)==null && marks.focusedId==goal.id)
    check(w.workMine(2,here.y)==MineResult.MINED)
    check(marks.route(w)==TrailRoute(goal,3,1))
    check(marks.focus(null) && marks.route(w)==TrailRoute(here,0,0))
    check(marks.focus(goal.id) && marks.remove(goal.id))
    check(marks.focusedId==null && marks.route(w)==TrailRoute(here,0,0))
    check(Trailmarks().focusedId==null && Trailmarks().route(Sandbox.decode(w.encode()))==null)
    println("Focused Trailmark: seed=$seed real walk, nearer pin no longer overrides, obstruction/no fallback/recovery, session-only")
}
