package com.shamelessabyss.vesperwake.core

/** Tile appearance only; never substitute this result for an actual tile query. */
object OreVisibility {
    fun glyph(world: Sandbox, light: LightField, x: Int, y: Int): Boolean =
        shown(x, y, world.isPlacedLumen(x,y), world::tile,
            { a, b -> b < world.groundDatum(a) }, { a, b -> light.at(a,b) > 0 })

    internal fun shown(x: Int, y: Int, placed: Boolean, tile: (Int,Int) -> Tile,
                       surfaceAir: (Int,Int) -> Boolean, revealedAir: (Int,Int) -> Boolean): Boolean {
        if (x == Int.MIN_VALUE || x == Int.MAX_VALUE || y == Int.MIN_VALUE || y == Int.MAX_VALUE ||
            tile(x,y) != Tile.LUMEN) return false
        if (placed) return true
        fun exposed(a: Int, b: Int) = tile(a,b) == Tile.AIR && (surfaceAir(a,b) || revealedAir(a,b))
        return exposed(x,y-1) || exposed(x-1,y) || exposed(x+1,y) || exposed(x,y+1)
    }
}
