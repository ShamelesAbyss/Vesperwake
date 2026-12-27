package com.shamelessabyss.vesperwake.core

/** Tile appearance only; never substitute this result for an actual tile query. */
object OreVisibility {
    const val HIDDEN: Byte = 0
    const val NATURAL: Byte = 1
    const val INSTALLED: Byte = 2

    fun appearance(world: Sandbox, light: LightField, x: Int, y: Int): Byte =
        classify(x,y,world.isPlacedLumen(x,y),world::appearanceTile,
            { a,b -> b < world.groundDatum(a) }, { a,b -> light.at(a,b) > 0 })

    fun glyph(world: Sandbox, light: LightField, x: Int, y: Int): Boolean =
        appearance(world,light,x,y) != HIDDEN

    internal fun shown(x: Int, y: Int, placed: Boolean, tile: (Int,Int) -> Tile,
                       surfaceAir: (Int,Int) -> Boolean, revealedAir: (Int,Int) -> Boolean): Boolean =
        classify(x,y,placed,tile,surfaceAir,revealedAir) != HIDDEN

    internal fun classify(x: Int, y: Int, placed: Boolean, tile: (Int,Int) -> Tile,
                           surfaceAir: (Int,Int) -> Boolean, revealedAir: (Int,Int) -> Boolean): Byte {
        if (x == Int.MIN_VALUE || x == Int.MAX_VALUE || y == Int.MIN_VALUE || y == Int.MAX_VALUE ||
            tile(x,y) != Tile.LUMEN) return HIDDEN
        if (placed) return INSTALLED
        fun exposed(a: Int, b: Int) = tile(a,b) == Tile.AIR && (surfaceAir(a,b) || revealedAir(a,b))
        return if(exposed(x,y-1) || exposed(x-1,y) || exposed(x+1,y) || exposed(x,y+1))
            NATURAL else HIDDEN
    }
}
