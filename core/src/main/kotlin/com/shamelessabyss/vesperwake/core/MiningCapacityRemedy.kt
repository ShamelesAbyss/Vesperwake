package com.shamelessabyss.vesperwake.core

/** Read-only advice after stock-limited mining. Placement still requires a valid tile. */
object MiningCapacityRemedy {
    data class Advice(val placeable:Tile,val workshopPlan:BackpackCatalog.Plan?)

    fun read(catalog:BackpackCatalog.Snapshot,blockedTile:Tile):Advice? {
        val stock=catalog.material(blockedTile) ?: return null
        if(stock.count!=Sandbox.MAX_EDITS || !stock.placeable) return null
        val plan=BackpackCatalog.Plan.entries.firstOrNull { choice ->
            val recipe=catalog.formula(choice.key) ?: return@firstOrNull false
            if(recipe.status!=BackpackCatalog.Status.READY || recipe.maxBatch<1) return@firstOrNull false
            val cost=recipe.ingredients.firstOrNull{it.tile==blockedTile}?.required ?: 0
            val output=if(recipe.outputTile==blockedTile) recipe.outputQuantity else 0
            cost>output
        }
        return Advice(blockedTile,plan)
    }
}
