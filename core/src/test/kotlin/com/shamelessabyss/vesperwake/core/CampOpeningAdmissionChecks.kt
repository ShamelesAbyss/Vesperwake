package com.shamelessabyss.vesperwake.core

fun checkCampOpeningAdmission() {
    val seed=(0L..1024L).first { seed ->
        val trial=Sandbox.begin(seed)
        trial.x==.5 && (-3..4).all{trial.groundDatum(it)==trial.groundDatum(0)}
    }
    val g=Sandbox.begin(seed)
    repeat(40){g.tick()}
    val y=g.groundDatum(0)
    check(g.campBuildCheck(2,y-1)==CampBuildStatus.NEEDS_MATERIALS)
    fun harvest(tx:Int,ty:Int) {
        val needed=g.requiredMiningTicks(g.tile(tx,ty)); check(needed>0)
        repeat(needed){i ->
            check(g.workMine(tx,ty)==if(i+1==needed) MineResult.MINED else MineResult.WORKING)
            g.tick()
        }
    }
    harvest(-2,y); harvest(-2,y+1); harvest(-2,y+2)
    check(g.craft(Recipe.PRESS_STONE) && g.count(Tile.MOSS)==1 && g.count(Tile.STONE)==1)
    val beforeExcavation=g.encode()
    val positive=Sandbox.decode(beforeExcavation)
    check(positive.campBuildCheck(2,y-1)==CampBuildStatus.READY)
    check(positive.campBuildCheck(2,y-2)==CampBuildStatus.UNSUPPORTED)
    check(positive.campBuildCheck(2,y)==CampBuildStatus.OCCUPIED)
    check(positive.campBuildCheck(100,y-1)==CampBuildStatus.OUT_OF_REACH)
    check(positive.buildCamp(2,y-1) && positive.isCamp(2,y-1))
    harvest(2,y); harvest(3,y)
    check((2..3).all{g.tile(it,y)==Tile.AIR && g.tile(it,y+1)==Tile.EARTH})
    check(g.placementCheck(2,y,Tile.STONE)==PlacementStatus.READY && g.placementCheck(3,y,Tile.MOSS)==PlacementStatus.READY)
    val prepared=g.encode(); val epoch=g.terrainEpoch
    check(g.campBuildCheck(2,y)==CampBuildStatus.EXCAVATED)
    check(!g.buildCamp(2,y) && prepared.contentEquals(g.encode()) && g.terrainEpoch==epoch)
    val separate=Sandbox.decode(prepared)
    check(separate.place(2,y,Tile.STONE) && separate.place(3,y,Tile.MOSS))
    check(!separate.isCamp(2,y))
    println("Camp opening mismatch seed=$seed ground=$y: natural opening above succeeds; excavated supported pair rejects despite both ordinary placement checks READY; byte-neutral rejection")
}
