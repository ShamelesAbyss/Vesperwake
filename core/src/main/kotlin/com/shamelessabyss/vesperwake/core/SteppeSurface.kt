package com.shamelessabyss.vesperwake.core

/** Candidate markings are derived from fixed world coordinates, not hidden minerals or lighting. */
object SteppeSurface {
    fun variant(x:Int,row:Int,datum:Int,moss:Boolean,openAbove:Boolean):Int {
        if(!moss || !openAbove || row!=datum || RegionClimate.at(x)!=Biome.VITRIAL_STEPPE) return -1
        val group=Math.floorDiv(x,4)
        var h=group xor 0x63afd271
        h=(h xor (h ushr 16))*0x45d9f3b
        h=(h xor (h ushr 16))*0x45d9f3b
        h=h xor (h ushr 16)
        return if(Math.floorMod(x,4)==(h and 3)) (h ushr 2) and 3 else -1
    }
}
