package com.shamelessabyss.vesperwake.core

/** Single worker-owned fallback when the rain renderer did not need a sky mask. */
class RainShelterProbe {
    private var owner:Sandbox?=null
    private var epoch=-1L
    private var cx=0
    private var cy=0
    private var shelter=false

    fun sheltered(world:Sandbox,x:Int,y:Int):Boolean {
        if(owner!==world || epoch!=world.terrainEpoch || x!=cx || y!=cy) {
            owner=world
            epoch=world.terrainEpoch
            cx=x
            cy=y
            shelter=world.tile(x,y)!=Tile.AIR || !world.openSkyAboveColumn(x,y)
        }
        return shelter
    }
}
