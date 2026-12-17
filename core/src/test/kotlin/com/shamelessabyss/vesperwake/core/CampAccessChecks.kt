package com.shamelessabyss.vesperwake.core

fun checkCampAccess() {
    val seed=1L
    val w=Sandbox.begin(seed)
    check(w.x==.5 && (-3..3).all { w.groundDatum(it)==w.groundDatum(0) })
    repeat(40) { w.tick() }
    val y=w.groundDatum(0)-1
    fun harvest(x:Int,y:Int) {
        val needed=w.requiredMiningTicks(w.tile(x,y))
        check(needed>0)
        repeat(needed) { i ->
            check(w.workMine(x,y)==if(i+1==needed) MineResult.MINED else MineResult.WORKING)
            w.tick()
        }
    }
    harvest(-2,y+1); harvest(-2,y+2); harvest(-2,y+3); harvest(-3,y+2)
    check(w.craft(Recipe.PRESS_STONE))
    check(w.buildCamp(2,y) && w.isCamp(2,y))
    val battle=GlassbackEncounter()
    check(w.canRestAtCamp(2,y) && battle.canPauseAtCamp(w,2,y,emptyList()))
    check(w.place(1,y,Tile.EARTH) && w.isCamp(2,y))
    val blockedBytes=w.encode(); val blockedEpoch=w.terrainEpoch
    check(!w.canRestAtCamp(2,y) && !battle.canPauseAtCamp(w,2,y,emptyList()))
    check(w.terrainEpoch==blockedEpoch && w.encode().contentEquals(blockedBytes))
    check(!Sandbox.decode(blockedBytes).canRestAtCamp(2,y))
    harvest(1,y)
    check(w.canRestAtCamp(2,y) && Sandbox.decode(w.encode()).canRestAtCamp(2,y))
    println("Camp access seed=$seed, earned build / near Earth obstruction / harvested reopening, byte-neutral queries")
}
