package com.shamelessabyss.vesperwake.core

fun checkFieldConstructionQuote() {
    val plan=FieldConstruction.TRAIL_CAMP
    val w=Sandbox.begin(2)
    repeat(40){w.tick()}
    val ground=w.groundDatum(0)
    fun quote(world:Sandbox=w)=plan.quote(BackpackCatalog.read(world))
    val blank=quote()
    check(!blank.materialsReady && blank.moss.missing==1 && blank.stone.missing==1)
    check(w.campBuildCheck(100,ground-1)==CampBuildStatus.OUT_OF_REACH)
    check(w.campBuildCheck(2,ground-1)==CampBuildStatus.NEEDS_MATERIALS)
    fun mine(x:Int,y:Int,material:Tile) {
        check(w.tile(x,y)==material)
        val needed=w.requiredMiningTicks(material)
        repeat(needed){i->
            check(w.workMine(x,y)==if(i+1==needed) MineResult.MINED else MineResult.WORKING)
            w.tick()
        }
    }
    mine(-2,ground,Tile.MOSS)
    mine(-2,ground+1,Tile.EARTH)
    mine(-2,ground+2,Tile.EARTH)
    val one=quote()
    check(!one.materialsReady && one.moss.missing==0 && one.stone.missing==1)
    check(w.craft(Recipe.PRESS_STONE))
    val stocked=w.encode(); val epoch=w.terrainEpoch
    val ready=quote()
    check(ready.materialsReady && ready.ingredients.map{it.tile}==listOf(Tile.MOSS,Tile.STONE))
    check(ready.ingredients.all{it.held==1 && it.required==1})
    check(w.campBuildCheck(2,ground-2)==CampBuildStatus.UNSUPPORTED && !w.buildCamp(2,ground-2))
    check(w.encode().contentEquals(stocked) && w.terrainEpoch==epoch)
    check(w.campBuildCheck(2,ground-1)==CampBuildStatus.READY && w.buildCamp(2,ground-1))
    check(w.isCamp(2,ground-1) && w.terrainEpoch==epoch+1 && ready.materialsReady)
    check(!quote().materialsReady && w.count(Tile.MOSS)==0 && w.count(Tile.STONE)==0)
    val built=w.encode()
    check(w.campBuildCheck(2,ground-1)==CampBuildStatus.NEEDS_MATERIALS)
    check(!w.buildCamp(2,ground-1) && built.contentEquals(w.encode()) && w.terrainEpoch==epoch+1)
    val reopen=Sandbox.decode(built)
    check(reopen.isCamp(2,ground-1) && quote(reopen)==quote() && reopen.encode().contentEquals(built))
    println("Field construction quote: earned Moss/pressed Stone, funded unsupported no spend, exact once-only camp payment and save replay")
}
