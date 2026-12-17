package com.shamelessabyss.vesperwake.core

/**
 * EIDOLITH's first procedural surface material: miniature lantern moss sporophytes.
 * All strokes are integer pixels within the top half of an existing 24px tile.
 * A zero ARGB pixel retains the original atlas paint under it. Not a light source.
 */
object EidolithMoss {
    const val SIDE = 24
    const val VARIANTS = 3

    // Palette travels from cool, deep teal at each stem's base to a pale moonlit
    // cap; muted brass is reserved for spores rather than a uniform bright edge.
    private val ink = 0xff294e4b.toInt()
    private val root = 0xff477967.toInt()
    private val stem = 0xff548878.toInt()
    private val leaf = 0xff83b994.toInt()
    private val shade = 0xffae8760.toInt()
    private val cap = 0xffe2c89a.toInt()
    private val glint = 0xfff3e4b9.toInt()

    fun pixels(variant: Int): IntArray {
        require(variant in 0 until VARIANTS)
        val out = IntArray(SIDE * SIDE)
        fun mark(x: Int, y: Int, color: Int) { out[y*SIDE+x] = color }
        // Integer branch and cap grammar generates three authored density beats
        // from the per-cell variant already assigned by the terrain registry.
        // Keep a two-pixel seam margin; no neighbor or world queries are needed.
        repeat(2 + variant % 2) { i ->
            val x = 5 + i * 7 + ((variant * 13 + i * 31) % 3) - 1
            val y = 8 + ((variant * 3 + i * 7) % 3)
            val turn = if ((variant + i) % 2 == 0) 1 else -1
            val z = y - 5 - ((variant + i) % 2)
            mark(x - 1, y + 1, ink)
            mark(x, y + 1, root)
            mark(x + 1, y, ink)
            for (d in 0..1) mark(x, y - d, stem)
            mark(x - turn, y - 2, root)
            mark(x - turn * 2, y - 3, leaf)
            for (r in (z + 2)..(y - 2)) mark(x + turn, r, stem)
            mark(x + turn, z + 1, shade)
            mark(x + turn * 2, z + 1, shade)
            mark(x + turn, z, glint)
            mark(x + turn * 2, z, cap)
        }
        return out
    }
}
