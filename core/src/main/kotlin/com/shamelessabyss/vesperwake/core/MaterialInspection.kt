package com.shamelessabyss.vesperwake.core

/** A local stock observation; reading it cannot spend or reserve an ingredient. */
object MaterialInspection {
    enum class Role { IN, OUT, IN_AND_OUT }
    data class RecipeLink(val formula:BackpackCatalog.Formula,val required:Int,val produced:Int) {
        val netPerCraft:Int get()=produced-required
        val role:Role get()=when {
            required>0 && produced>0 -> Role.IN_AND_OUT
            required>0 -> Role.IN
            else -> Role.OUT
        }
    }
    data class Card(val tile:Tile,val count:Int,val selected:Boolean,val placeable:Boolean,val links:List<RecipeLink>) {
        val usedIn:List<RecipeLink> get()=links.filter{it.required>0}
        val producedBy:List<RecipeLink> get()=links.filter{it.produced>0}
    }
    fun read(catalog:BackpackCatalog.Snapshot,tile:Tile,selected:Tile):Card? {
        if(tile==Tile.AIR || tile==Tile.BEDROCK) return null
        val stack=catalog.material(tile)?:return null
        val links=BackpackCatalog.Plan.entries.mapNotNull { plan ->
            val formula=catalog.formula(plan.key)?:return@mapNotNull null
            val used=formula.ingredients.firstOrNull{it.tile==tile}?.required?:0
            val made=if(formula.outputTile==tile) formula.outputQuantity else 0
            if(used==0 && made==0) null
            else RecipeLink(formula.copy(ingredients=formula.ingredients.toList()),used,made)
        }
        return Card(tile,stack.count,tile==selected,stack.placeable,links)
    }
}
