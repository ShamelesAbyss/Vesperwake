package com.shamelessabyss.vesperwake.core

/** A local stock observation; reading it cannot spend or reserve an ingredient. */
object MaterialInspection {
    enum class Role { IN, OUT, IN_AND_OUT }
    data class StonePreparation(val craftsToCover:Int,val earthRequired:Int,val currentlyPossible:Int)
    data class Requirements(val missing:List<BackpackCatalog.Ingredient>,val outputSlotsNeeded:Int,
                            val needsStartingLumen:Boolean,val stonePreparation:StonePreparation?,
                            val alreadyOwned:Boolean)
    data class RecipeLink(val formula:BackpackCatalog.Formula,val required:Int,val produced:Int,
                          val requirements:Requirements) {
        val netPerCraft:Int get()=produced-required
        val role:Role get()=when {
            required>0 && produced>0 -> Role.IN_AND_OUT
            required>0 -> Role.IN
            else -> Role.OUT
        }
    }
    data class Card(val tile:Tile,val count:Int,val selected:Boolean,val placeable:Boolean,val links:List<RecipeLink>) {
        val stackCapacity:Int get()=Sandbox.MAX_EDITS
        val stackRoom:Int get()=(stackCapacity-count).coerceAtLeast(0)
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
            else RecipeLink(formula.copy(ingredients=formula.ingredients.toList()),used,made,requirements(catalog,formula))
        }
        return Card(tile,stack.count,tile==selected,stack.placeable,links)
    }

    private fun requirements(catalog:BackpackCatalog.Snapshot,formula:BackpackCatalog.Formula):Requirements {
        if(formula.status==BackpackCatalog.Status.ALREADY_OWNED)
            return Requirements(emptyList(),0,false,null,true)
        val missing=formula.ingredients.filter{it.missing>0}
        val output=formula.outputTile
        val outputSlotsNeeded=if(output==null) 0 else {
            val held=catalog.material(output)?.count?:0
            val consumed=formula.ingredients.firstOrNull{it.tile==output}?.required?:0
            (held-consumed+formula.outputQuantity-Sandbox.MAX_EDITS).coerceAtLeast(0)
        }
        val lacksLumen=formula.plan==BackpackCatalog.Plan.KINDLE_LUMEN && missing.any{it.tile==Tile.LUMEN}
        val stoneNeed=missing.firstOrNull{it.tile==Tile.STONE}?.missing?:0
        val press=catalog.formula(BackpackCatalog.Plan.PRESS_STONE.key)
        val earthCost=press?.ingredients?.firstOrNull{it.tile==Tile.EARTH}?.required?:0
        val stonePreparation=if(stoneNeed>0 && press!=null && press.outputTile==Tile.STONE &&
                press.outputQuantity>0 && earthCost>0) {
            val copies=(stoneNeed+press.outputQuantity-1)/press.outputQuantity
            StonePreparation(copies,copies*earthCost,minOf(copies,press.maxBatch))
        } else null
        return Requirements(missing,outputSlotsNeeded,lacksLumen,stonePreparation,false)
    }
}
