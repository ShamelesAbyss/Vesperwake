package com.shamelessabyss.vesperwake.core

fun checkMaterialAffordability() {
    val press=BackpackCatalog.Plan.PRESS_STONE
    val kindle=BackpackCatalog.Plan.KINDLE_LUMEN
    val pick=BackpackCatalog.Plan.MOSSBOUND_PICK
    val cap=Sandbox.MAX_EDITS
    fun recipe(plan:BackpackCatalog.Plan,t:Tile,e:Int=0,m:Int=0,s:Int=0,l:Int=0,owned:Boolean=false)=
        checkNotNull(MaterialInspection.read(BackpackCatalog.fromStock(e,m,s,l,owned),t,Tile.AIR))
            .links.single{it.formula.plan==plan}
    val pressMissing=recipe(press,Tile.STONE,e=1,s=cap)
    check(pressMissing.formula.status==BackpackCatalog.Status.NEEDS_INGREDIENTS)
    check(pressMissing.requirements.missing.single()==BackpackCatalog.Ingredient(Tile.EARTH,2,1))
    check(pressMissing.requirements.outputSlotsNeeded==1 && pressMissing.requirements.stonePreparation==null)
    val pressFull=recipe(press,Tile.STONE,e=2,s=cap)
    check(pressFull.formula.status==BackpackCatalog.Status.OUTPUT_STACK_FULL && pressFull.requirements.outputSlotsNeeded==1)
    val pressReady=recipe(press,Tile.STONE,e=2,s=cap-1)
    check(pressReady.formula.status==BackpackCatalog.Status.READY && pressReady.requirements.outputSlotsNeeded==0)
    val kindleMissing=recipe(kindle,Tile.LUMEN,e=2,m=1)
    check(kindleMissing.requirements.needsStartingLumen && kindleMissing.netPerCraft==1)
    check(kindleMissing.requirements.missing.map{it.tile to it.missing}==listOf(Tile.STONE to 1,Tile.LUMEN to 1))
    check(kindleMissing.requirements.stonePreparation==MaterialInspection.StonePreparation(1,2,1))
    val kindleFull=recipe(kindle,Tile.LUMEN,m=1,s=1,l=cap)
    check(!kindleFull.requirements.needsStartingLumen && kindleFull.requirements.outputSlotsNeeded==1)
    val kindleReady=recipe(kindle,Tile.LUMEN,m=1,s=1,l=cap-1)
    check(kindleReady.formula.status==BackpackCatalog.Status.READY && kindleReady.requirements.outputSlotsNeeded==0)
    val pickUnready=recipe(pick,Tile.STONE,e=2,m=1)
    check(pickUnready.requirements.stonePreparation==MaterialInspection.StonePreparation(2,4,1))
    check(pickUnready.requirements.missing.single().missing==2)
    val pickOwned=recipe(pick,Tile.STONE,owned=true)
    check(pickOwned.requirements==MaterialInspection.Requirements(emptyList(),0,false,null,true))
    val w=Sandbox.begin(8)
    repeat(20){w.tick()}
    val x=kotlin.math.floor(w.x).toInt(); val y=(0..20).first{w.tile(x,it)==Tile.MOSS}
    check(w.workMine(x,y)==MineResult.MINED)
    val bytes=w.encode(); val epoch=w.terrainEpoch
    val card=checkNotNull(MaterialInspection.read(BackpackCatalog.read(w),Tile.MOSS,Tile.MOSS))
    val tracked=card.links.single{it.formula.plan==pick}
    check(card.count==1 && tracked.requirements.missing.single().tile==Tile.STONE)
    check(tracked.requirements.stonePreparation==MaterialInspection.StonePreparation(2,4,0))
    check(w.encode().contentEquals(bytes) && w.terrainEpoch==epoch)
    println("Material affordability: aggregate blockers, real seed stock, missing starting Lumen and Press Stone alternative passed")
}
