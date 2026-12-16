package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

fun checkNaturalEconomy() {
    for ((name,seed,column) in listOf(Triple("Fen Three",0L,3),Triple("Long Glass",8L,0),Triple("Deep Ridge",9L,-3))) {
        val s=Sandbox.begin(seed)
        check(floor(s.x).toInt()==column && s.count(Tile.LUMEN)==0 && !s.ownsMossboundPick) { "$name natural spawn" }
        val originY=s.y
        repeat(20){s.tick()}
        fun mineBelow(expected:Tile) {
            val initial=ToolRay.trace(s.x,s.y,0.0,1.0,1.0,s::tile).mine ?: error("$name no downward target at ${s.x},${s.y}")
            check(initial.x==column && s.tile(initial.x,initial.y)==expected) { "$name expected $expected, saw ${s.tile(initial.x,initial.y)} at $initial" }
            val ticks=s.requiredMiningTicks(expected)
            repeat(ticks) { i ->
                check(ToolRay.trace(s.x,s.y,0.0,1.0,1.0,s::tile).mine==initial) { "$name shifted mid-mine" }
                check(s.workMine(initial.x,initial.y)==if(i+1==ticks) MineResult.MINED else MineResult.WORKING)
                s.tick()
            }
            repeat(20){s.tick()}
        }
        mineBelow(Tile.MOSS)
        repeat(4){mineBelow(Tile.EARTH)}
        check(s.count(Tile.EARTH)==4 && s.count(Tile.MOSS)==1 && s.count(Tile.STONE)==0)
        repeat(2){check(s.craft(Recipe.PRESS_STONE))}
        check(s.craftMossboundPick() && s.count(Tile.EARTH)==0 && s.count(Tile.MOSS)==0 && s.count(Tile.STONE)==0)
        mineBelow(Tile.LUMEN)
        check(s.count(Tile.LUMEN)==1 && s.y>originY+4)
        val choice=ToolRay.trace(s.x,s.y,0.0,-1.0,1.0,s::tile).build ?: error("$name no lamp target")
        check(s.place(choice.x,choice.y,Tile.LUMEN)) { "$name lamp target $choice not placeable from ${s.x},${s.y}" }
        val bytes=s.encode(); val r=Sandbox.decode(bytes)
        check(bytes.contentEquals(r.encode()) && r.ownsMossboundPick && r.isPlacedLumen(choice.x,choice.y) && r.count(Tile.LUMEN)==0)
        check(r.currentSurveyStep()==SurveyStep.DONE)
        println("Natural route $name: seed=$seed workTicks=${s.clockTicks} shaftDepth=${s.y-originY} lamp=$choice")
    }
}
