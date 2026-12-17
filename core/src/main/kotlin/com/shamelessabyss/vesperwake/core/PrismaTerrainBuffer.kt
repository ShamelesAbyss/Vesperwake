package com.shamelessabyss.vesperwake.core

/**
 * UI/render-thread owned terrain scratch, not authoritative world state.
 * The returned array is borrowed until the next [prepare]; consume synchronously,
 * do not retain it or use it as an authoritative input. Not thread-safe.
 */
class PrismaTerrainBuffer {
    private var output=IntArray(0)

    /**
     * Recomputes every cell on every call, including when inputs mutate in place.
     * Only hidden Lumen is camouflaged as Stone; all other tile IDs pass through.
     * Validates before changing retained scratch. Empty input is supported.
     */
    fun prepare(cells:IntArray,oreAppearance:ByteArray):IntArray {
        require(cells.size==oreAppearance.size) { "Terrain and ore appearance sizes must match" }
        require(cells.size<=128*128) { "Terrain exceeds the 128 by 128 viewport bound" }
        if(output.size!=cells.size) output=IntArray(cells.size)
        var i=0
        while(i<cells.size) {
            val tile=cells[i]
            output[i]=if(tile==Tile.LUMEN.ordinal && oreAppearance[i]==OreVisibility.HIDDEN)
                Tile.STONE.ordinal else tile
            i++
        }
        return output
    }
}
