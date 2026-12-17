package com.shamelessabyss.vesperwake.core

/** A stable ornamental silhouette; never an item, light source, hazard, or mineral signal. */
object FenSurface {
    fun reed(x:Int,y:Int,datum:Int,moss:Boolean,knownOpenAbove:Boolean):Int {
        if(!moss || !knownOpenAbove || y!=datum || RegionClimate.at(x)!=Biome.LANTERNFEN) return -1
        val g=Math.floorDiv(x,6)
        var h=g xor 0x36771aa5
        h=(h xor (h ushr 16))*0x45d9f3b
        h=(h xor (h ushr 16))*0x45d9f3b
        h=h xor (h ushr 16)
        return if(Math.floorMod(x,6)==Math.floorMod(h,6)) (h ushr 4) and 1 else -1
    }
}
