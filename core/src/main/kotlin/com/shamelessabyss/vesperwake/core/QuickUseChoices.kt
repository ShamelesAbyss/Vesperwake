package com.shamelessabyss.vesperwake.core

/** Read-only projection for an explicit quick-use picker. Selection is independent of stock. */
object QuickUseChoices {
    data class Option(val tile:Tile,val count:Int?,val selected:Boolean) {
        val available:Boolean get()=tile==Tile.AIR || (count?:0)>0
    }

    fun options(current:Tile,earth:Int,moss:Int,stone:Int,lumen:Int):List<Option> {
        require(earth in 0..Sandbox.MAX_EDITS && moss in 0..Sandbox.MAX_EDITS &&
            stone in 0..Sandbox.MAX_EDITS && lumen in 0..Sandbox.MAX_EDITS)
        return listOf(
            Option(Tile.AIR,null,current==Tile.AIR),
            Option(Tile.EARTH,earth,current==Tile.EARTH),
            Option(Tile.MOSS,moss,current==Tile.MOSS),
            Option(Tile.STONE,stone,current==Tile.STONE),
            Option(Tile.LUMEN,lumen,current==Tile.LUMEN)
        )
    }
}
