package com.shamelessabyss.vesperwake.core


/** Quiet, screen-only mineral hems; no ties to tile materials, mining or emitted light. */
object StrataFoliation {
    const val MIN_TILE_PIXELS = 17f
    const val INK = 0x279C80C1

    /** One candidate per four world columns for each middle layer, stable across camera pans. */
    fun visibleAt(column: Int, band: Int): Boolean {
        if (band !in 1..2) return false
        val group = Math.floorDiv(column, 4)
        return Math.floorMod(column, 4) == (mix(group, band) and 3)
    }

    /** Keep the center at least one tile inside either strata boundary. */
    fun depth(column: Int, band: Int): Float {
        val top = CaveStrata.depth(band)
        val bottom = CaveStrata.depth(band + 1)
        val fraction = ((mix(column, band) ushr 11) and 0xff) / 255f
        return top + 1f + (bottom - top - 2f) * fraction
    }

    fun halfWidth(column: Int, band: Int): Float =
        .24f + ((mix(column, band) ushr 3) and 7) * .016f

    fun tilt(column: Int, band: Int): Float =
        (((mix(column, band) ushr 19) and 7) - 3.5f) * .028f

    private fun mix(column: Int, band: Int): Int {
        var bits = column xor (band * -1640531527)
        bits = (bits xor (bits ushr 16)) * -2048144789
        bits = (bits xor (bits ushr 13)) * -1028477387
        return bits xor (bits ushr 16)
    }
}
