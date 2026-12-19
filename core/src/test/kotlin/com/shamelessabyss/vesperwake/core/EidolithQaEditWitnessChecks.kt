// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import com.shamelessabyss.vesperwake.core.EidolithQaEditWitness.Mode
import com.shamelessabyss.vesperwake.core.EidolithQaEditWitness.Scope
import com.shamelessabyss.vesperwake.core.EidolithQaEditWitness.Target

object EidolithQaEditWitnessChecks {
@JvmStatic fun main(args:Array<String>) {
    val gate=EidolithQaEditWitness()
    val scope=Scope(3,1,9,1)
    val mine=Target(Mode.MINE,-8,7,2)
    val adjacent=mine.copy(x=-7)
    val placed=mine.copy(mode=Mode.PLACE,sourceTile=0)
    gate.bind(scope)
    gate.offered(scope,1,mine)
    check(!gate.permits(9,mine) && !gate.acknowledge(scope,2))
    check(!gate.acknowledge(scope.copy(surface=2),1))
    check(gate.acknowledge(scope,1) && gate.permits(9,mine))
    check(!gate.permits(9,adjacent) && !gate.permits(9,placed) && !gate.permits(8,mine))
    check(!gate.permits(9,mine.copy(sourceTile=0)))
    gate.offered(scope,2,mine)
    check(gate.permits(9,mine))
    check(gate.acknowledge(scope,2))
    gate.offered(scope,3,adjacent)
    check(!gate.permits(9,mine) && !gate.permits(9,adjacent))
    check(!gate.acknowledge(scope,2) && gate.acknowledge(scope,3))
    check(gate.permits(9,adjacent))
    gate.offered(scope,4,null)
    check(!gate.permits(9,adjacent) && gate.acknowledge(scope,4))
    gate.offered(scope,5,mine)
    gate.bind(null)
    check(!gate.acknowledge(scope,5) && !gate.permits(9,mine))
    val newer=scope.copy(surface=4)
    gate.bind(newer)
    gate.offered(newer,1,placed)
    check(!gate.acknowledge(scope,1) && gate.acknowledge(newer,1) && gate.permits(9,placed))
    val world=Sandbox(8L)
    val ground=world.groundElevation(0)
    val otherGround=world.groundElevation(1)
    fun fromWorld(mode:Mode,x:Int,y:Int)=Target(mode,x,y,world.tile(x,y).ordinal)
    fun mineIfObserved(x:Int,y:Int):MineResult =
        if(gate.permits(9,fromWorld(Mode.MINE,x,y))) world.workMine(x,y) else MineResult.REJECTED
    val before=world.count(Tile.MOSS)
    val first=fromWorld(Mode.MINE,0,ground)
    gate.bind(newer)
    gate.offered(newer,1,first)
    check(mineIfObserved(0,ground)==MineResult.REJECTED)
    check(gate.acknowledge(newer,1))
    gate.offered(newer,2,first) // Actor/lighting may animate while the exact target is unchanged.
    check(mineIfObserved(1,otherGround)==MineResult.REJECTED)
    check(world.tile(1,otherGround)==Tile.MOSS)
    check(mineIfObserved(0,ground)==MineResult.MINED)
    check(world.tile(0,ground)==Tile.AIR && world.count(Tile.MOSS)==before+1)
    check(mineIfObserved(0,ground)==MineResult.REJECTED) // Source material changed; do not reuse old proof.
    check(gate.acknowledge(newer,2))
    val fill=fromWorld(Mode.PLACE,0,ground)
    gate.offered(newer,3,fill)
    check(!gate.permits(9,fill) && gate.acknowledge(newer,3) && gate.permits(9,fill))
    check(world.placeWithResult(0,ground,Tile.MOSS)==PlacementResult.Placed)
    check(world.tile(0,ground)==Tile.MOSS && world.count(Tile.MOSS)==before)
    println("Strict QA target receipts: stale/hidden/refused, exact Sandbox mine and place passed.")
}
}
