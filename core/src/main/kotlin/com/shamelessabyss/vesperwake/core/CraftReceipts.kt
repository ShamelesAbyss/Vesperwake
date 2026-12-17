package com.shamelessabyss.vesperwake.core

enum class CraftDenial { INVALID_QUANTITY, MISSING_INGREDIENTS, OUTPUT_STACK_FULL, ALREADY_OWNED, UNAVAILABLE }

sealed interface CraftResult {
    data class Crafted(val plan:BackpackCatalog.Plan,val amount:Int):CraftResult
    data class Rejected(val reason:CraftDenial):CraftResult
}

/** Simulation lane only. An action receipt, not a preview or reservation. */
fun Sandbox.craftWithResult(plan:BackpackCatalog.Plan,amount:Int):CraftResult {
    fun rejected(reason:CraftDenial)=CraftResult.Rejected(reason)
    if(amount !in 1..Sandbox.MAX_EDITS) return rejected(CraftDenial.INVALID_QUANTITY)
    val recipe=plan.recipe
    if(recipe==null) {
        if(amount!=1) return rejected(CraftDenial.INVALID_QUANTITY)
        if(ownsMossboundPick) return rejected(CraftDenial.ALREADY_OWNED)
        return if(craftMossboundPick()) CraftResult.Crafted(plan,amount)
        else rejected(CraftDenial.MISSING_INGREDIENTS)
    }
    if(craft(recipe,amount)) return CraftResult.Crafted(plan,amount)
    // Existing mutator preflights atomically. Classify failure against unchanged live stock.
    for(i in Tile.MOSS.ordinal..Tile.LUMEN.ordinal) {
        val tile=Tile.entries[i]
        val cost=recipe.cost(tile)
        val made=if(tile==recipe.output)recipe.units else 0
        val decline=(cost-made).coerceAtLeast(0)
        val required=cost.toLong()+(amount.toLong()-1L)*decline
        if(count(tile).toLong()<required) return rejected(CraftDenial.MISSING_INGREDIENTS)
    }
    val out=recipe.output
    val result=count(out).toLong()+amount.toLong()*(recipe.units-recipe.cost(out))
    if(result>Sandbox.MAX_EDITS) return rejected(CraftDenial.OUTPUT_STACK_FULL)
    return rejected(CraftDenial.UNAVAILABLE)
}
