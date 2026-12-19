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
        // Each lantern bends just below the capsule. Light falls from the left
        // regardless of the bend, so adjacent caps share the same highlight.
        fun lantern(x: Int, base: Int, tip: Int, lean: Int) {
            val head = x + lean
            mark(x - 1, base + 1, ink)
            mark(x, base + 1, root)
            mark(x + 1, base, ink)
            mark(x, base, root)
            mark(x - lean, base - 1, root)
            mark(x - 2 * lean, base - 2, leaf)
            for (y in tip + 3 until base) mark(x, y, stem)
            mark(head, tip + 3, root)
            mark(head, tip + 2, ink)
            mark(head - 1, tip + 1, shade)
            mark(head, tip + 1, cap)
            mark(head + 1, tip + 1, shade)
            mark(head, tip, glint)
            mark(head + 1, tip, cap)
        }

        // Sparse, paired and mature patches. Stagger roots as well as caps
        // so a long run of crowns does not form two horizontal rows of lights.
        when (variant) {
            0 -> {
                lantern(8, 9, 3, -1)
                mark(14, 9, ink)
                mark(15, 9, root)
                mark(15, 8, stem)
                mark(16, 7, leaf)
            }
            1 -> {
                lantern(5, 9, 4, 1)
                lantern(12, 8, 2, -1)
                lantern(19, 10, 5, 1)
            }
            2 -> {
                lantern(10, 10, 5, -1)
                lantern(17, 9, 2, 1)
            }
        }
        return out
    }
}
