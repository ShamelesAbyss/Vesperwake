package com.shamelessabyss.vesperwake.core

fun checkSwitchbackPacking() {
    val cost=Sandbox.SWITCHBACK_STONE_COST
    val rate=Recipe.PRESS_STONE.cost(Tile.EARTH)
    val units=Recipe.PRESS_STONE.units
    check(cost>1 && rate>0 && units>0)
    fun batches(missing:Int)=(missing+units-1)/units
    fun quote(stone:Int,earth:Int)=SwitchbackPacking.read(BackpackCatalog.fromStock(earth,0,stone,0,false))
    val empty=quote(0,0)
    check(empty.stoneCarried==0 && empty.stoneRequired==cost && empty.stoneMissing==cost)
    check(empty.earthForMissing==batches(cost)*rate && empty.additionalEarthNeeded==empty.earthForMissing)
    check(!empty.materialsReady && !empty.canPressMissingNow && empty.maxPressBatches==0)
    val partial=quote(cost-1,rate-1)
    check(partial.stoneMissing==1 && partial.earthCarried==rate-1 &&
        partial.earthForMissing==rate && partial.additionalEarthNeeded==1)
    check(!partial.materialsReady && !partial.canPressMissingNow)
    val press=quote(cost-1,rate)
    check(press.stoneMissing==1 && press.canPressMissingNow && !press.materialsReady)
    val ready=quote(cost,0)
    check(ready.materialsReady && ready.stoneMissing==0 && ready.pressBatchesForMissing==0 &&
        ready.earthForMissing==0 && !ready.canPressMissingNow)
    val max=Sandbox.MAX_EDITS
    val full=quote(max,max)
    check(full.stoneCarried==max && full.materialsReady && full.maxPressBatches==0 && full.earthForMissing==0)
    val room=quote(max-units,max)
    check(room.stoneCarried==max-units && room.materialsReady && room.maxPressBatches==1 && room.additionalEarthNeeded==0)
    val pristine=Sandbox.begin(-117)
    val bytes=pristine.encode()
    check(SwitchbackPacking.read(BackpackCatalog.read(pristine))==empty && pristine.encode().contentEquals(bytes))
    println("SWITCHBACK_PACK_PASS: exact shared material formula, missing versus pressable, full carried count and pure snapshot")
}
