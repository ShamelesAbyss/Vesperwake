package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.MaterialInspection
import com.shamelessabyss.vesperwake.core.Tile

/** Pure source-level copy checks; no Android settings, clock, or app data. */
internal fun verifyRecipeRequirementCopy() {
    fun link(plan:BackpackCatalog.Plan,tile:Tile,e:Int=0,m:Int=0,s:Int=0,l:Int=0,owned:Boolean=false)=
        checkNotNull(MaterialInspection.read(BackpackCatalog.fromStock(e,m,s,l,owned),tile,Tile.AIR))
            .links.single { it.formula.plan==plan }
    val press=BackpackCatalog.Plan.PRESS_STONE
    val kindle=BackpackCatalog.Plan.KINDLE_LUMEN
    val pick=BackpackCatalog.Plan.MOSSBOUND_PICK
    val stone=link(press,Tile.STONE,e=1,s=8192)
    check(RecipeRequirementText.lines(stone,Tile.STONE)==listOf("Missing: Earth ×1.","Make room for 1 more Stone."))
    val kindleWithMoss=link(kindle,Tile.MOSS,e=2,m=1)
    check(RecipeRequirementText.lines(kindleWithMoss,Tile.MOSS)==listOf(
        "Missing: Stone ×1, Lumen ×1.","Find a Lumen to start Kindle Lumen.",
        "Press Stone: 1 batch would use 2 Earth. Ready now: 1."))
    check(RecipeRequirementText.lines(kindleWithMoss,Tile.LUMEN).none{it.contains("Find a Lumen")})
    val pickMissing=link(pick,Tile.MOSS,e=2,m=1)
    check(RecipeRequirementText.lines(pickMissing,Tile.MOSS)==listOf(
        "Missing: Stone ×2.","Press Stone: 2 batches would use 4 Earth. Ready now: 1."))
    check(RecipeRequirementText.lines(link(pick,Tile.MOSS,owned=true),Tile.MOSS).isEmpty())
    check(RecipeRequirementText.lines(link(kindle,Tile.LUMEN,m=1,s=1,l=1),Tile.LUMEN).isEmpty())
}
