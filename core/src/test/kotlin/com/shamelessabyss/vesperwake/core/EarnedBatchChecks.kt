package com.shamelessabyss.vesperwake.core

fun checkEarnedBatch() {
    val g=Sandbox.begin(8L)
    repeat(20){g.tick()}
    for(y in 10..14) {
        val material=if(y==10) Tile.MOSS else Tile.EARTH
        val target=ToolRay.Cell(0,y)
        val count=g.requiredMiningTicks(material)
        check(count>0 && g.tile(0,y)==material)
        repeat(count) { i ->
            check(ToolRay.trace(g.x,g.y,0.0,1.0,1.0,g::tile).mine==target)
            check(g.workMine(0,y)==if(i+1==count) MineResult.MINED else MineResult.WORKING)
            g.tick()
        }
        repeat(20){g.tick()}
    }
    check(g.count(Tile.EARTH)==4 && g.count(Tile.MOSS)==1 && g.maxCraftBatch(Recipe.PRESS_STONE)==2)
    val prior=g.encode()
    check(!g.craft(Recipe.PRESS_STONE,3) && prior.contentEquals(g.encode()))
    check(g.craft(Recipe.PRESS_STONE,2))
    val after=g.encode()
    // Header/position and terrain ledger unchanged; inventory and CRC are allowed to differ.
    check(prior.copyOfRange(0,41).contentEquals(after.copyOfRange(0,41)))
    check(prior.copyOfRange(57,prior.size-4).contentEquals(after.copyOfRange(57,after.size-4)))
    val restored=Sandbox.decode(after)
    check(restored.seed==8L && restored.count(Tile.MOSS)==1 && restored.count(Tile.STONE)==2 &&
        restored.count(Tile.EARTH)==0 && restored.count(Tile.LUMEN)==0 && !restored.ownsMossboundPick)
    check(!restored.craft(Recipe.PRESS_STONE,1) && restored.encode().contentEquals(after))
    println("Seed 8 natural five aimed extractions, atomic oversubscribe rejected without change; two Stone crafted, exact edit ledger and decoded save verified")
}
