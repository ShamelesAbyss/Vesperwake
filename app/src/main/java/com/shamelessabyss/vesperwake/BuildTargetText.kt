package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.PlacementStatus
import com.shamelessabyss.vesperwake.core.Tile

/** A one-line observation. Ready prompts Use, but does not promise placement. */
internal object BuildTargetText {
    private class Labels(name:String) {
        val aim="Aim to place ${name.lowercase()}"
        val ready="Use to place ${name.lowercase()}"
        val invalid="$name · cannot be placed"
        val reach="$name · out of reach"
        val empty="$name · none carried"
        val occupied="$name · tile occupied"
        val body="$name · overlaps your position"
        val limit="$name · world edit limit reached"
    }
    private val labels=mapOf(Tile.EARTH to Labels("Earth"),Tile.MOSS to Labels("Moss"),
        Tile.STONE to Labels("Stone"),Tile.LUMEN to Labels("Lumen"))

    fun hint(material:Tile,stock:Int,status:PlacementStatus?):String {
        val label=labels[material] ?: return "No build material selected"
        return when(status) {
            null->if(stock<=0) label.empty else label.aim
            PlacementStatus.READY->label.ready
            PlacementStatus.INVALID_MATERIAL->label.invalid
            PlacementStatus.OUT_OF_REACH->label.reach
            PlacementStatus.NO_STOCK->label.empty
            PlacementStatus.OCCUPIED->label.occupied
            PlacementStatus.BODY_OVERLAP->label.body
            PlacementStatus.EDIT_LIMIT->label.limit
        }
    }
}
