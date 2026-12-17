package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

enum class LandmarkKind(val title:String,val fieldNote:String) {
    LANTERN_PERCH("Lantern Perch","Your lamp marks this moss-and-stone shelter. Stand nearby on solid ground, choose Rest at trail camp from Craft, aim at its Stone or Moss, and press Use."),
    CHIME_ARCH("Chime Arch","Natural lumen hangs between two stone shoulders. The passage is two tiles high; the ore can be mined.")
}
data class FieldLandmark(val x:Int,val y:Int,val kind:LandmarkKind)

/** Pure live-terrain query. Call at tile/terrain revision changes, not every render frame. */
fun Sandbox.fieldLandmark(cx:Int,cy:Int):FieldLandmark? {
    if(cx !in -999980..999980 || cy !in -80..112) return null
    for(r in 0..8) for(dy in -r..r) {
        val dx = r - abs(dy)
        landmarkAt(cx-dx,cy+dy)?.let { return it }
        if(dx!=0) landmarkAt(cx+dx,cy+dy)?.let { return it }
    }
    return null
}

internal fun Sandbox.landmarkAt(x:Int,y:Int):FieldLandmark? {
    return when(RegionClimate.at(x)) {
        Biome.LANTERNFEN -> {
            if(RegionClimate.at(x+1)!=Biome.LANTERNFEN || !isCamp(x,y)) return null
            // A player-placed lamp on the stone side, visible from the free side above the moss.
            if(!isPlacedLumen(x,y-1) || tile(x+1,y-1)!=Tile.AIR || tile(x+1,y-2)!=Tile.AIR) return null
            FieldLandmark(x,y,LandmarkKind.LANTERN_PERCH)
        }
        Biome.VITRIAL_STEPPE -> {
            if(RegionClimate.at(x-1)!=Biome.VITRIAL_STEPPE || RegionClimate.at(x+1)!=Biome.VITRIAL_STEPPE) return null
            if(tile(x,y)!=Tile.LUMEN || isPlacedLumen(x,y) || tile(x-1,y)!=Tile.STONE || tile(x+1,y)!=Tile.STONE) return null
            for(col in x-1..x+1) if(tile(col,y+1)!=Tile.AIR || tile(col,y+2)!=Tile.AIR) return null
            FieldLandmark(x,y,LandmarkKind.CHIME_ARCH)
        }
    }
}
