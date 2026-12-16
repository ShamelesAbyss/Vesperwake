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
