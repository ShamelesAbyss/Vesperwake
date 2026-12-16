package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

fun checkRecipeTracker() {
    val cap=Sandbox.MAX_EDITS
    val press=BackpackCatalog.Plan.PRESS_STONE
    val kindle=BackpackCatalog.Plan.KINDLE_LUMEN
    val pick=BackpackCatalog.Plan.MOSSBOUND_PICK
    fun project(plan:BackpackCatalog.Plan,e:Int=0,m:Int=0,s:Int=0,l:Int=0,owned:Boolean=false)=
        RecipeTracker.read(BackpackCatalog.fromStock(e,m,s,l,owned),plan)
    val absent=project(kindle,m=1,s=1)
    check(absent.observedStatus==BackpackCatalog.Status.NEEDS_INGREDIENTS &&
        absent.missingIngredients.single()==BackpackCatalog.Ingredient(Tile.LUMEN,1,0))
    check(absent.outputTile==Tile.LUMEN && absent.outputQuantity==2 && absent.outputTool==null)
    val blocked=project(kindle,m=1,s=1,l=cap)
    check(blocked.observedStatus==BackpackCatalog.Status.OUTPUT_STACK_FULL && blocked.missingIngredients.isEmpty())
    val ready=project(kindle,m=1,s=1,l=cap-1)
    check(ready.observedStatus==BackpackCatalog.Status.READY && ready.missingIngredients.isEmpty())
    val owned=project(pick,owned=true)
    check(owned.observedStatus==BackpackCatalog.Status.ALREADY_OWNED && owned.missingIngredients.isEmpty())
    check(owned.outputTile==null && owned.outputTool==BackpackCatalog.Tool.MOSSBOUND_PICK)
    check(project(press,e=1,s=cap).let{it.observedStatus==BackpackCatalog.Status.NEEDS_INGREDIENTS &&
        it.missingIngredients.single()==BackpackCatalog.Ingredient(Tile.EARTH,2,1)})
    check(project(press,e=2,s=cap).observedStatus==BackpackCatalog.Status.OUTPUT_STACK_FULL)
    check(project(pick).missingIngredients.map{it.tile to it.missing}==listOf(Tile.MOSS to 1,Tile.STONE to 2))
    val sample=BackpackCatalog.fromStock(2,1,2,1,false)
    check(runCatching{RecipeTracker.read(sample.copy(recipes=emptyList()),press)}.exceptionOrNull() is IllegalArgumentException)
    val mutable=sample.recipes.first().ingredients.toMutableList()
    val before=RecipeTracker.read(sample.copy(recipes=listOf(sample.recipes.first().copy(ingredients=mutable))),press)
    mutable.clear()
    check(before.ingredients.single().required==2)
    val fresh=Sandbox.begin(8)
    repeat(20){fresh.tick()}
    val x=floor(fresh.x).toInt()
    val top=(0..20).first{fresh.tile(x,it)==Tile.MOSS}
    val original=fresh.encode()
    val beforeMoss=RecipeTracker.read(BackpackCatalog.read(fresh),pick)
    check(fresh.encode().contentEquals(original) && beforeMoss.missingIngredients.size==2)
    check(fresh.workMine(x,top)==MineResult.MINED)
    val earned=fresh.encode()
    val afterMoss=RecipeTracker.read(BackpackCatalog.read(fresh),pick)
    check(afterMoss.missingIngredients.single().tile==Tile.STONE && beforeMoss.missingIngredients.size==2)
    check(fresh.encode().contentEquals(earned))
    println("Recipe tracking: explicit plan, shortages/full/owned/ready separated, real earned Moss and no mutation")
}
