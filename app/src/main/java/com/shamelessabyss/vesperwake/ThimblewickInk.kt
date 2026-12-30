// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** A cross section for Around you. The print shows only the occupied walls
 * in the paused survey. No coordinates, saved history or mutable inventory. */
internal data class ThimblewickInk private constructor(val west: Int, val east: Int) {
    companion object {
        const val W = 216
        const val H = 64
        fun from(bed: Understory): ThimblewickInk {
            val other = bed.sibling?.stage ?: -1
            return if (bed.dir < 0) ThimblewickInk(bed.stage, other) else ThimblewickInk(other, bed.stage)
        }
    }

    fun pixels(): IntArray {
        val ink = 0x140f25
        val rock = 0x30213e
        val shadow = 0x201833
        val clay = 0x8e4249
        val brick = 0xdb6647
        val honey = 0xffb451
        val silk = 0xffefbb
        val lake = 0x23637a
        val moss = 0x59b888
        val mint = 0x97ffe0
        val p = IntArray(W * H) { ink or -0x1000000 }
        fun bar(x: Int, y: Int, w: Int, h: Int, color: Int) {
            for (v in y until y+h) p.fill(color or -0x1000000, v*W + x, v*W + x+w)
        }
        fun bead(x: Int, y: Int, color: Int) = bar(x, y, 1, 1, color)
        fun side(left: Boolean, stage: Int) {
            fun line(x: Int, y: Int, w: Int, h: Int, color: Int) =
                bar(if (left) x else W - x - w, y, w, h, color)
            val cap = if (left) mint else 0xffffaa89.toInt()
            val trim = if (left) 0x398688 else 0xd36268
            // Glacial strata and the old shoreline, exposed in a cut.
            for (j in 0..13) {
                val edge = 17 + abs(7 - j) * 2 + (j*13 + if (left) 2 else 5) % 8
                line(edge, j*4, 108-edge, 4, if (j < 7) shadow else rock)
                line(edge-8, j*4, 8, 4, if (j%2 == 0) 0x382c51 else 0x271f3c)
                line(edge-8, j*4, 5, 1, 0x594261)
            }
            for (i in 0..23) line(30 + i*29%75, 5 + i*i*7%48, 1, 1, 0x906279)
            for (j in 0..6) {
                val x = 43 + 9*j
                val h = 3 + (j*j*7 + if (left) 8 else 11) % 10
                line(x, 0, 5, h/2, ink)
                line(x+1, 0, 2, h, ink)
                line(x+1, h, 1, 2, lake)
            }
            if (stage < 0) {
                for (j in 0..4) {
                    line(16+8*j, 40+3*j, 15, 5, 0x584263)
                    line(16+8*j, 40+3*j, 11, 1, 0xb67772)
                }
                line(42, 53, 22, 3, shadow)
                line(44, 52, 11, 2, clay)
                line(74, 48, 3, 3, 0x907288)
                return
            }
            // Alcove. Light travels through the courses of the mushroom.
            val living = stage == 3
            val light = when (stage) { 1 -> 0xf27cad; 2 -> honey; 3 -> mint; else -> 0x729ccb }
            val frame = if (living) 0x205859 else if (stage == 0) 0x42324c else clay
            line(17, 51, 80, 4, frame)
            line(18, 50, 80, 2, if (living) moss else 0xdb9166)
            line(20, 52, 76, 1, ink)
            line(23, 25, 56, 25, ink)
            line(26, 27, 50, 22, frame)
            for (x in 28..75 step 7) line(x, 27, 1, 22, shadow)
            line(24, 23, 55, 4, shadow)
            for (x in 24..76 step 5) {
                line(x, 23, 3, 4, trim)
                line(x, 25, 2, 1, light)
            }
            // Shingled parasol and a brass rain chain.
            for (i in 0..4) {
                val inset = i*i + 3*i
                line(13+inset, 20-3*i, 75-2*inset, 3, if (i%2 == 0) trim else frame)
                line(14+inset, 20-3*i, 73-2*inset, 1, if (i<3) cap else light)
                for (v in 0..2) line(22+inset+v*4, 21-3*i, 2, 1, silk)
            }
            line(83, 23, 1, 12, honey)
            line(81, 33, 5, 4, brick)
            line(82, 33, 3, 3, silk)
            line(83, 38, 1, 2, honey)
            if (left) {
                // Potter's kiln with a stepped firebox and jars on the lip.
                line(30, 31, 17, 19, clay)
                line(27, 37, 23, 13, brick)
                line(29, 34, 19, 4, brick)
                line(33, 38, 11, 11, ink)
                line(31, 41, 15, 8, ink)
                for (i in 0..4) {
                    val h = 2 + (i*7 + stage) % 6
                    line(34+2*i, 48-h, 2, h, if (stage == 0) clay else honey)
                }
                for (j in 0..2) {
                    line(32+5*j, 28, 3, 3, honey)
                    line(33+5*j, 27, 1, 2, brick)
                }
            } else {
                // Loom with a partially woven diamond.
                line(28, 30, 19, 2, honey)
                line(29, 28, 2, 22, clay)
                line(44, 28, 2, 22, clay)
                for (i in 0..4) {
                    line(33+2*i, 32, 1, 15, silk)
                    line(33+2*i, 34, 2, 10, lake)
                    line(33+2*i, 35+abs(i-2), 2, 7-2*abs(i-2), light)
                }
                line(28, 47, 19, 2, brick)
            }
            // The maker, at the door. Facing across the shaft.
            line(52, 31, 21, 19, ink)
            line(55, 28, 15, 4, ink)
            line(54, 45, 15, 5, trim)
            line(55, 43, 15, 2, brick)
            line(58, 38, 2, 4, silk)
            line(66, 38, 2, 4, silk)
            line(50, 35, 25, 2, honey)
            line(52, 32, 21, 3, trim)
            line(55, 29, 15, 3, cap)
            line(59, 28, 7, 2, silk)
            line(70, 42, 3, 3, honey)
            if (living) {
                for (i in 0..5) {
                    val x = 76 + 4*i
                    val h = 3 + (i*7)%6
                    line(x, 50-h, 1, h, moss)
                    line(x-1, 49-h, 4, 2, mint)
                }
                line(82, 43, 10, 6, clay)
                line(81, 42, 12, 2, honey)
                line(83, 39, 8, 3, silk)
                line(85, 40, 1, 1, ink)
                line(89, 40, 1, 1, ink)
            }
        }
        side(true, west)
        side(false, east)
        for (i in 0..33) bead(94 + i*7%28, 4 + i*i*3%51, if (i%3 == 1) mint else honey)
        if (west == 3 && east == 3) {
            for (i in -15..15) {
                val y = 22 + i*i/44
                bar(108+i, y, 1, 2, moss)
                if (i%4 == 0) bar(107+i, y-3, 3, 3, mint)
            }
            bar(107, 24, 2, 10, honey)
            bar(104, 34, 8, 6, brick)
            bar(105, 32, 6, 7, honey)
            bar(106, 33, 2, 3, silk)
            // Purl's cloth and three dishes. The pale one is for a guest.
            bar(93, 53, 30, 5, rock)
            bar(92, 51, 32, 2, clay)
            bar(100, 51, 16, 5, lake)
            bar(99, 51, 18, 1, mint)
            for (x in 101..115 step 3) bar(x, 55, 1, 2, moss)
            for (x in listOf(96, 108, 120)) {
                bar(x-2, 49, 5, 2, if (x == 108) honey else brick)
                bar(x-3, 48, 7, 1, if (x == 108) silk else honey)
            }
            bar(107, 45, 1, 2, mint)
            bar(108, 43, 1, 2, mint)
            bead(107, 42, silk)
        }
        for (i in 0..2) {
            bar(6+i*3, 58+i*2, W-12-i*6, 1, if (i == 0) clay else rock)
            bar(103+i*2, 58+i*2, 10-i*4, 1, honey)
        }
        return p
    }
}
