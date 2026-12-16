package com.shamelessabyss.vesperwake.core

fun checkCamp() {
    fun surface(w:Sandbox,col:Int)=(1..18).first { w.tile(col,it)==Tile.MOSS }
    val seed=(0L..1024L).first { val w=Sandbox(it); val s=surface(w,0); (-3..3).all { surface(w,it)==s } }
    val w=Sandbox.begin(seed)
    check(w.x==.5)
    repeat(40) { w.tick() }
    val y=surface(w,0)-1
    val empty=w.encode()
    check(!w.buildCamp(1,y) && empty.contentEquals(w.encode()))
    fun mine(x:Int,y:Int) {
        val needed=w.requiredMiningTicks(w.tile(x,y))
        check(needed>0)
        repeat(needed) { n ->
            check(w.workMine(x,y)==if(n+1==needed) MineResult.MINED else MineResult.WORKING)
            w.tick()
        }
    }
    mine(-2,y+1); mine(-2,y+2); mine(-2,y+3)
    check(w.craft(Recipe.PRESS_STONE) && w.count(Tile.MOSS)==1 && w.count(Tile.STONE)==1)
    val funded=w.encode()
    check(!w.buildCamp(0,y) && !w.buildCamp(100,y) && !w.buildCamp(1,y+1) && !w.buildCamp(1,y-1))
    check(funded.contentEquals(w.encode()))
    val stamp=w.terrainEpoch
    check(w.buildCamp(1,y) && w.terrainEpoch==stamp+1)
    check(w.count(Tile.MOSS)==0 && w.count(Tile.STONE)==0 && w.canRestAtCamp(1,y))
    val restored=Sandbox.decode(w.encode())
    check(restored.isCamp(1,y) && restored.canRestAtCamp(1,y))
    check(restored.mine(1,y) && !restored.isCamp(1,y))
    val enemy=listOf(Sighting(7,Species.GLASSBACK,0,y+1,Intent.WARN))
    val fight=GlassbackEncounter()
    fight.step(w.clockTicks,w.x,w.y,enemy)
    check(fight.warning!=null && !fight.restAtCamp(w,1,y,emptyList()))
    repeat(GlassbackEncounter.TELL.toInt()) { w.tick(); fight.step(w.clockTicks,w.x,w.y,enemy) }
    check(fight.resolve==2 && !fight.restAtCamp(w,1,y,emptyList()))
    repeat(96) { w.tick(); fight.step(w.clockTicks,w.x,w.y,emptyList()) }
    check(!fight.restAtCamp(w,1,y,enemy))
    check(fight.restAtCamp(w,1,y,emptyList()) && fight.resolve==3)
    check(!fight.restAtCamp(w,1,y,emptyList()))
    println("Trail Camp: earned resources, atomic placement, v3 replay, site removal and danger-gated rest passed")
}
