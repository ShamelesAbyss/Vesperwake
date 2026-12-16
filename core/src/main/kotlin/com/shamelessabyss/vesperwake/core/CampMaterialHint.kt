package com.shamelessabyss.vesperwake.core

/** Gives a next action for missing supplies. Affordability is not a site check. */
fun FieldConstruction.Quote.materialHint():String {
    val missingMoss=moss.missing
    val missingStone=stone.missing
    val press=Recipe.PRESS_STONE
    val earthPerBatch=press.cost(Tile.EARTH)
    val stoneAction="Mine Stone or use Press Stone in the Workshop ($earthPerBatch Earth → ${press.units} Stone)."
    return when {
        missingMoss>0 && missingStone>0 ->
            "Need $missingMoss Moss and $missingStone Stone. Mine surface Moss. $stoneAction"
        missingMoss>0 -> "Need $missingMoss Moss. Mine surface Moss."
        missingStone>0 -> "Need $missingStone Stone. $stoneAction"
        else -> "Materials ready. Find two naturally open tiles with solid footing."
    }
}

/** A read-only stock forecast, never a site check or a craft command. */
data class CampMaterialGuidance(val text:String,val showPressStone:Boolean)

fun campMaterialGuidance(snapshot:BackpackCatalog.Snapshot):CampMaterialGuidance {
    val quote=FieldConstruction.TRAIL_CAMP.quote(snapshot)
    val missing=quote.stone.missing
    if(missing==0) return CampMaterialGuidance(quote.materialHint(),false)
    val formula=checkNotNull(snapshot.formula(BackpackCatalog.Plan.PRESS_STONE.key))
    val press=Recipe.PRESS_STONE
    check(press.output==Tile.STONE && press.units>0)
    val batches=(missing+press.units-1)/press.units
    val earthNeeded=batches*press.cost(Tile.EARTH)
    val earth=snapshot.material(Tile.EARTH)?.count ?:0
    val moss=quote.moss.missing
    val mossAction=if(moss>0) "Mine surface Moss: $moss more needed. " else ""
    val stoneAction=when {
        formula.maxBatch>=batches -> "You have enough Earth to press the missing Stone, or you can mine it."
        earth<earthNeeded -> "Mine the missing Stone, or gather ${earthNeeded-earth} more Earth for Press Stone."
        else -> "Mine the missing Stone. Press Stone cannot currently make the required batch."
    }
    return CampMaterialGuidance(mossAction+stoneAction,true)
}
