// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Sedge sews from the dry edge of the bank. BAN1 owns the watch and the bite.
 * The Hero's rod and the one live float still belong to Tidehand. */
internal object Bankwatch {
    const val LIMIT = 80
    private const val INK = 0xff1c1533.toInt()
    private const val PLUM = 0xff543057.toInt()
    private const val OXIDE = 0xffac4447.toInt()
    private const val CLAY = 0xffe48359.toInt()
    private const val PEACH = 0xffffbb79.toInt()
    private const val AMBER = 0xffffb329.toInt()
    private const val FLAX = 0xffffedb0.toInt()
    private const val TIDE = 0xff194563.toInt()
    private const val TEAL = 0xff168588.toInt()
    private const val JADE = 0xff64e4be.toInt()
    private const val SILK = 0xffb2ffea.toInt()

    fun draw(b: LumenQuadBatch, home: Homestead?, mx: Float, my: Float, cx: Double, cy: Double,
             u: Float, animate: Boolean, heroX: Double, heroY: Double, tick: Long) {
        if (home == null || abs(home.bankOffset) !in 2..6 || home.bankStage !in 0..2 ||
            home.boards !in 1..6 || !b.artReady || !b.canFitScene(LIMIT) ||
            u !in 1f..2048f || !mx.isFinite() || !my.isFinite() || mx <= 0f || my <= 0f) return
        val bank = home.x + home.bankOffset
        val dir = if (home.bankOffset > 0) 1 else -1
        val ox = mx + (bank + .5 - cx).toFloat() * u
        val oy = my + (home.y - cy).toFloat() * u
        if (!(ox + u / 2 > 0 && ox - u / 2 < mx * 2 && oy > 0 && oy - 2 * u < my * 2)) return

        // Keep the stool fixed as the Hero passes. All marks stay inside the
        // two air cells above the bank, including a fully extended pennant.
        val px = u / 32
        fun cut(x: Int, z: Int, w: Int, h: Int, top: Int, foot: Int = top) {
            val l = if (dir > 0) x else -x - w
            b.gradient(ox + l * px, oy - (z + h) * px, ox + (l + w) * px, oy - z * px, top, foot)
        }
        val t = if (animate) (tick.coerceAtLeast(0) % 240).toInt() else 50
        val idle = home.bankStage == 0
        val bite = home.bankStage == 2
        val visitor = abs(heroX - bank - .5) <= .64 && abs(heroY - home.y + .72) < .78
        val shuttle = abs(t % 60 - 30) / 6
        val lift = if (bite) 4 else if (visitor) 2 else if (idle && shuttle == 0) -1 else 0
        val collar = 17 + lift + if (t % 80 < 29) 1 else 0

        // A tarred creel with two bands of willow and a spare spool.
        cut(-16, 0, 27, 2, 0x9713152b.toInt())
        cut(-15, 1, 13, 9, INK)
        cut(-14, 2, 11, 7, CLAY, PLUM)
        cut(-15, 4, 13, 1, PLUM)
        cut(-12, 2, 2, 7, PEACH, OXIDE)
        cut(-16, 8, 15, 2, AMBER, OXIDE)
        cut(-1, 1, 9, 8, INK)
        cut(-3, 6, 9, 6, INK)
        cut(-1, 7, 6, 4, PLUM, TIDE)
        cut(1, 2, 4, 6, OXIDE, PLUM)
        cut(1, 2, 6, 2, PEACH, OXIDE)
        cut(1, 6, 4, 1, CLAY)

        // Waxed oilcloth with two foam stripes and a coral sash.
        cut(-14, 8, 17, collar - 6, INK)
        cut(-12, 9, 13, collar - 8, TEAL, TIDE)
        cut(-12, 9, 12, 1, JADE)
        cut(-11, 11, 3, 4, TIDE)
        cut(-12, collar - 3, 13, 2, JADE, TEAL)
        cut(-15, collar - 7, 3, 7, OXIDE, PLUM)
        cut(-15, collar - 4, 3, 1, AMBER)
        cut(-13, collar - 1, 15, 3, CLAY, OXIDE)

        // The ferry folk pin a split reed to a broad, upturned rain hat.
        // Sedge's earring is a tiny brass net weight.
        cut(-12, collar + 2, 15, 10, INK)
        cut(-7, collar + 3, 9, 8, PEACH, CLAY)
        cut(-12, collar + 5, 6, 5, PLUM, INK)
        cut(-13, collar + 3, 3, 5, OXIDE, PLUM)
        cut(-10, collar + 2, 2, 4, AMBER, CLAY)
        cut(-10, collar + 4, 2, 1, FLAX)
        cut(-2, collar + 6, 2, if (t in 193..197) 1 else 3, INK)
        cut(-7, collar + 4, 2, 1, CLAY)
        cut(0, collar + 5, 3, 2, PEACH)
        val brim = collar + 10
        cut(-16, brim, 24, 3, INK)
        cut(-15, brim + 1, 22, 2, FLAX, CLAY)
        cut(-13, brim + 3, 17, 3, TEAL, TIDE)
        cut(-11, brim + 6, 12, 3, JADE, TEAL)
        cut(-9, brim + 9, 7, 1, SILK)
        cut(-12, brim + 3, 16, 1, OXIDE)
        cut(-10, brim + 2, 4, 4, FLAX, CLAY)
        cut(-9, brim + 3, 2, 2, OXIDE)
        cut(-13, brim + 6, 3, 5, JADE, TEAL)
        cut(-15, brim + 10, 3, 4, SILK, JADE)
        cut(-10, brim + 8, 2, 5, JADE, TEAL)

        if (idle) {
            // Weave the white shuttle through two rows of turquoise knots.
            cut(4, 2, 12, 12, TIDE, INK)
            for (i in 0..1) for (j in 0..1) {
                val x = 4 + i * 6
                val z = 2 + j * 6
                cut(x, z + 2, 2, 2, TEAL)
                cut(x + 2, z, 2, 2, JADE)
                cut(x + 2, z + 4, 2, 2, JADE)
                cut(x + 4, z + 2, 2, 2, TEAL)
            }
            cut(3, 13, 13, 2, FLAX, CLAY)
            cut(13, 12, 3, 5, AMBER, OXIDE)
        } else {
            // The short blue winding fork doubles as a signal mast. The
            // swallowtail opens only on a confirmed bite, even at rest.
            val top = if (bite) 60 else 29 + abs(t % 48 - 24) / 8
            cut(10, 4, 4, top - 4, INK)
            cut(11, 5, 2, top - 6, PEACH, OXIDE)
            cut(9, top - 2, 6, 3, FLAX, CLAY)
            if (bite) {
                val wave = (t % 40) / 5
                cut(9, 56, 5, 2, FLAX)
                for (i in 0..3) {
                    val z = 47 + abs((wave + i) % 8 - 4)
                    val x = 6 - 5 * i
                    cut(x, z, 5, 10, OXIDE, PLUM)
                    cut(x, z + 2, 5, 7, AMBER, CLAY)
                    cut(x, z + 9, 5, 1, FLAX)
                }
                val tips = 47 + abs((wave + 3) % 8 - 4)
                cut(-14, tips - 1, 5, 3, CLAY, OXIDE)
                cut(-12, tips + 2, 3, 2, AMBER, CLAY)
                cut(-14, tips + 8, 5, 3, FLAX, AMBER)
                cut(-12, tips + 6, 3, 2, AMBER)
                // A white catch on the cloth, swimming inland.
                val fish = 50 + abs((wave + 2) % 8 - 4)
                cut(-6, fish + 1, 8, 2, FLAX)
                cut(-4, fish, 4, 4, FLAX)
                cut(-4, fish + 2, 1, 1, OXIDE)
                cut(2, fish, 2, 4, FLAX)
                cut(9, 47, 5, 2, AMBER)
                cut(10, 59, 4, 4, FLAX, AMBER)
            } else {
                cut(8, top - 12, 8, 9, TIDE)
                cut(9, top - 11, 6, 7, JADE, TEAL)
                cut(8, top - 8, 8, 1, SILK)
                cut(9, top - 13, 6, 2, FLAX, CLAY)
            }
        }

        val wrist = if (idle) 3 + shuttle else 10
        val hand = when {
            bite -> 20 + abs(t % 40 - 20) / 6
            !idle -> 14 + abs(t % 48 - 24) / 8
            visitor -> 16
            else -> 9 + abs(t % 30 - 15) / 3
        }
        val elbow = (collar - 5 + hand) / 2 - 2
        cut(-8, elbow, 9, collar - elbow - 1, INK)
        cut(-7, elbow + 1, 7, collar - elbow - 3, TEAL, TIDE)
        cut(-4, elbow - 1, 9, 6, INK)
        cut(-3, elbow, 7, 4, TEAL, TIDE)
        cut(-6, collar - 3, 4, 1, JADE)
        cut(1, elbow, wrist + 2, hand + 4 - elbow, INK)
        cut(2, elbow + 1, wrist, hand + 2 - elbow, TEAL, TIDE)
        cut(2, hand + 2, wrist - 2, 1, JADE)
        cut(wrist - 3, hand - 1, 3, 4, JADE, TEAL)
        cut(wrist, hand, 4, 3, PEACH, CLAY)
        if (idle) {
            cut(wrist + 2, hand + 1, 2, 7, FLAX, AMBER)
            cut(wrist + 2, hand + 5, 2, 1, OXIDE)
        } else {
            cut(wrist + 1, hand + 1, 3, 1, OXIDE)
            cut(wrist + 1, hand + 2, 2, 1, FLAX)
        }
    }
}
