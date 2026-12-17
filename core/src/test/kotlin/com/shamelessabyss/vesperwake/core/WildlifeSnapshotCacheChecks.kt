package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

fun checkWildlifeExactSnapshotCache() {
    var evaluations=0;var reference=0
    val cache=WildlifeSnapshotCache{w->evaluations++;Wildlife.nearby(w)}
    fun observe(w:Sandbox):List<Sighting> {
        reference++
        val baseline=Wildlife.nearby(w)
        return cache.read(w).also{check(it==baseline)}
    }
    val w=Sandbox.begin(-14L)
    repeat(25){w.tick()}
    val moss=ToolRay.Cell(floor(w.x).toInt(),w.groundDatum(floor(w.x).toInt()))
    check(ToolRay.trace(w.x,w.y,0.0,1.0,1.0,w::tile).mine==moss)
    check(w.workMine(moss.x,moss.y)==MineResult.MINED)
    val original=observe(w)
    check(observe(w)===original && evaluations==1)
    val block=ToolRay.Cell(11,5)
    val dx=block.x+.5-w.x;val dy=block.y+.5-w.y
    val strength=(kotlin.math.hypot(dx,dy)-ToolRay.MIN_RANGE)/(ToolRay.MAX_RANGE-ToolRay.MIN_RANGE)
    check(ToolRay.trace(w.x,w.y,dx,dy,strength,w::tile).build==block)
    val tick=w.clockTicks; val x=w.x;val y=w.y
    check(w.place(block.x,block.y,Tile.MOSS))
    check(w.clockTicks==tick && w.x==x && w.y==y)
    val obstructed=observe(w)
    check(original.single{it.id==0L}.x==7 && obstructed.single{it.id==0L}.x==11)
    check(observe(w)===obstructed && evaluations==2)
    val reopened=Sandbox.decode(w.encode())
    val fromOther=observe(reopened)
    check(fromOther==obstructed && observe(reopened)===fromOther && evaluations==3)
    // A controlled duplicate-reader trace, not a measurement of how often Android hits this lane.
    repeat(192){i->
        reopened.tick(Input(move=i/21%3-1,jump=i%27==0))
        val first=observe(reopened)
        check(observe(reopened)===first)
    }
    check(reference==390 && evaluations==195)
    println("WILDLIFE_SNAPSHOT_CACHE_PASS: $reference original calls vs $evaluations memoized evaluations; real same-tick edit moves Mosskipper x7 to x11; equal list reads")
}
