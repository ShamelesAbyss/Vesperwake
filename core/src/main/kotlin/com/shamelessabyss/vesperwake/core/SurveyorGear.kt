package com.shamelessabyss.vesperwake.core

/** Draw-only equipment projection from the same owned stock and selected mode as the hotbar. */
enum class SurveyorGear {
    EMPTY, FIELD_PICK, MOSSBOUND_PICK, EARTH, MOSS, STONE, LUMEN;

    companion object {
        fun read(mode:Tile,ownsMossboundPick:Boolean,equippedMaterialCount:Int):SurveyorGear =
            when {
                mode==Tile.AIR -> if(ownsMossboundPick) MOSSBOUND_PICK else FIELD_PICK
                equippedMaterialCount<=0 -> EMPTY
                else -> when(mode) {
                    Tile.EARTH -> EARTH
                    Tile.MOSS -> MOSS
                    Tile.STONE -> STONE
                    Tile.LUMEN -> LUMEN
                    else -> EMPTY
                }
            }
    }
}
