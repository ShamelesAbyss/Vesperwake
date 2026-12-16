package com.shamelessabyss.vesperwake.core

/** One intentionally chosen recipe, observed from one stock snapshot. Never a craft authorization. */
object RecipeTracker {
    data class View(val plan:BackpackCatalog.Plan,val ingredients:List<BackpackCatalog.Ingredient>,
                    val observedStatus:BackpackCatalog.Status,val outputTile:Tile?,
                    val outputQuantity:Int,val outputTool:BackpackCatalog.Tool?) {
        val missingIngredients:List<BackpackCatalog.Ingredient> get()=
            if(observedStatus==BackpackCatalog.Status.NEEDS_INGREDIENTS) ingredients.filter{it.missing>0}
            else emptyList()
    }
    fun read(catalog:BackpackCatalog.Snapshot,plan:BackpackCatalog.Plan):View {
        val formula=requireNotNull(catalog.formula(plan.key)) { "Selected plan is absent from catalog" }
        require(formula.ingredients.size<=4)
        return View(plan,formula.ingredients.toList(),formula.status,formula.outputTile,
            formula.outputQuantity,formula.outputTool)
    }
}
