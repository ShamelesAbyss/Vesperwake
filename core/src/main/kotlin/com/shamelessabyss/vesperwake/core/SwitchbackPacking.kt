package com.shamelessabyss.vesperwake.core

/** A stock-only forecast. Having these supplies never certifies a build site. */
object SwitchbackPacking {
    data class Quote(
        val stoneCarried:Int,val stoneRequired:Int,val stoneMissing:Int,
        val earthCarried:Int,val pressBatchesForMissing:Int,val earthForMissing:Int,
        val additionalEarthNeeded:Int,val maxPressBatches:Int,
    ) {
        val materialsReady:Boolean get()=stoneMissing==0
        val canPressMissingNow:Boolean get()=stoneMissing>0 && pressBatchesForMissing<=maxPressBatches
    }

    fun read(snapshot:BackpackCatalog.Snapshot):Quote {
        val press=Recipe.PRESS_STONE
        check(press.output==Tile.STONE && press.units>0)
        val required=Sandbox.SWITCHBACK_STONE_COST
        val stone=snapshot.material(Tile.STONE)?.count ?:0
        val earth=snapshot.material(Tile.EARTH)?.count ?:0
        val missing=(required-stone).coerceAtLeast(0)
        val batches=(missing+press.units-1)/press.units
        val earthCost=batches*press.cost(Tile.EARTH)
        val capacity=checkNotNull(snapshot.formula(BackpackCatalog.Plan.PRESS_STONE.key)).maxBatch
        return Quote(stone,required,missing,earth,batches,earthCost,(earthCost-earth).coerceAtLeast(0),capacity)
    }
}
