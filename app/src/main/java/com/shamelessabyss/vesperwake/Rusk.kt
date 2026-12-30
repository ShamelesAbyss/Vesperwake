// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** One live roof, read from this frame's HOM1. The open wings are a signal
 * from Rust. Breath, a glance at the Hero and wind in the thatch are local. */
internal object Rusk {
    const val LIMIT = 96

    private const val INK = 0xff20152f.toInt()
    private const val SLATE = 0xff493752.toInt()
    private const val WINE = 0xff812941.toInt()
    private const val RUST = 0xffbf4033.toInt()
    private const val COPPER = 0xffff7541.toInt()
    private const val HONEY = 0xffffbf38.toInt()
    private const val IVORY = 0xffffefb1.toInt()
    private const val BARK = 0xff744243.toInt()
    private const val WILLOW = 0xffde8b4e.toInt()
    private const val REED = 0xff246567.toInt()
    private const val JADE = 0xff56c99b.toInt()
    private const val EYE = 0xff87fff0.toInt()

    fun draw(b: LumenQuadBatch, home: Homestead?, mx: Float, my: Float, cx: Double, cy: Double,
             u: Float, animate: Boolean, heroX: Double, heroY: Double, tick: Long) {
        if (home == null || home.roost !in 1..2 || !b.artReady || !b.canFitScene(LIMIT) ||
            !u.isFinite() || u < 1f || u > 2048f || !mx.isFinite() || !my.isFinite() ||
            mx <= 0f || my <= 0f) return
        val center = home.x + .5
        val floor = home.y - 3.0
        val ox = mx + (center - cx).toFloat() * u
        val oy = my + (floor - cy).toFloat() * u
        if (!(ox + 1.5f * u > 0 && ox - 1.5f * u < mx * 2 && oy > 0 && oy - 2 * u < my * 2)) return

        // Positive z rises from the roof. Every cut, even at full stretch,
        // fits between -48 and 48 and below the two-cell ceiling at 64.
        val px = u / 32f
        fun cut(x: Int, z: Int, w: Int, h: Int, top: Int, foot: Int = top) {
            b.gradient(ox + x * px, oy - (z + h) * px, ox + (x + w) * px, oy - z * px, top, foot)
        }
        val guard = home.roost == 2
        val t = if (animate) (tick.coerceAtLeast(0) % 240L).toInt() else 48
        val curious = animate && !guard && abs(heroX - center) < 3 && abs(heroY - floor) < 3
        val bob = if (guard) 3 else abs(t % 60 - 30) / 14
        val nod = if (curious) ((21 - abs(t % 120 - 42)) / 5).coerceIn(0, 3) else 0
        val flick = abs(t % 80 - 40) / 12

        // The cup is woven into the ridge. A sprig caught in the binding
        // rocks in the breeze, independently of the bird's breathing.
        cut(-15, 0, 30, 4, INK)
        cut(-18, 3, 36, 5, INK)
        cut(-20, 7, 40, 3, INK)
        cut(-13, 2, 26, 5, WILLOW, BARK)
        cut(-16, 5, 32, 3, BARK)
        cut(-18, 8, 14, 2, WILLOW)
        cut(4, 8, 14, 2, WILLOW)
        cut(-12, 5, 13, 2, HONEY, WILLOW)
        cut(-4, 2, 13, 2, BARK)
        cut(4, 6, 10, 2, IVORY, WILLOW)
        cut(-9, 4, 3, 7, RUST, WINE)
        cut(8, 2, 3, 5, RUST, WINE)
        cut(14, 8, 5, 5, REED)
        cut(17, 11, 4 + flick, 3, JADE, REED)
        cut(19 + flick, 13, 4, 2, JADE)
        cut(14, 12, 2, 4 + flick, JADE, REED)

        // Two parted streamers, one barred in gold. Leave a clear wedge
        // of sky between the tips even when the wings are raised.
        val tail = if (guard) 11 else 13 + bob
        cut(-21, tail, 18, 8, INK)
        cut(-29, tail + 4, 13, 6, INK)
        cut(-36, tail + 6 + flick, 11, 4, INK)
        cut(-30, tail - 3, 14, 5, INK)
        cut(-34, tail - 5, 7, 4, INK)
        cut(-33, tail + 7 + flick, 4, 2, SLATE)
        cut(-29, tail + 6, 13, 2, COPPER)
        cut(-20, tail + 2, 14, 5, RUST, WINE)
        cut(-28, tail - 1, 13, 2, RUST)
        cut(-26, tail + 5, 2, 4, HONEY)
        cut(-31, tail - 4, 2, 3, IVORY)

        if (guard) {
            // The shoulders hold their ground while three separated
            // flight feathers flex. Keep the full warning in a still frame.
            val beat = abs(t % 30 - 15) / 3
            fun wing(side: Int) {
                fun quill(x: Int, z: Int, w: Int, h: Int, top: Int, foot: Int = top) {
                    cut(if (side > 0) x else -x - w, z, w, h, top, foot)
                }
                quill(4, 17, 14, 16, INK)
                quill(11, 23, 15, 15, INK)
                quill(19, 29, 14, 13 + beat, INK)
                quill(25, 34, 14, 11 + beat, INK)
                quill(23, 40 + beat, 5, 10, INK)
                quill(31, 42 + beat, 6, 11, INK)
                quill(39, 42 + beat, 6, 12, INK)
                quill(42, 48 + beat, 5, 7, INK)
                quill(36, 38 + beat, 6, 7, INK)
                quill(33, 43 + beat, 2, 8, SLATE)
                quill(24, 41 + beat, 3, 6, RUST, WINE)
                quill(40, 48 + beat, 5, 3, IVORY, WILLOW)
                quill(21, 32, 9, 9 + beat, COPPER, WINE)
                quill(28, 36 + beat, 8, 4, IVORY, HONEY)
                quill(13, 26, 12, 10 + beat, RUST, WINE)
                quill(7, 21, 12, 10, COPPER, RUST)
                quill(15, 31 + beat, 7, 3, HONEY, COPPER)
            }
            wing(-1)
            wing(1)
        }

        // The talons hold the same sticks as the chest rises.
        cut(-5, 9, 3, 6 + bob, HONEY, RUST)
        cut(3, 9, 3, 6 + bob, HONEY, RUST)
        cut(-6, 9, 6, 2, IVORY, HONEY)
        cut(2, 9, 6, 2, IVORY, HONEY)
        cut(-11, 14 + bob, 21, 12, INK)
        cut(-7, 12, 14, 16 + bob, INK)
        cut(-9, 16 + bob, 17, 9, RUST, WINE)
        cut(-5, 14, 11, 10 + bob, COPPER, WINE)
        cut(1, 17 + bob, 6, 10, IVORY, WILLOW)
        cut(-3, 19 + bob, 6, 3, IVORY, HONEY)
        cut(-1, 15, 2, 3, WINE)
        cut(-5, 17 + bob, 2, 2, IVORY)

        if (!guard) {
            // Folded coverts overlap like the shakes on the roof.
            cut(-16, 16 + bob, 14, 8, INK)
            cut(-10, 20 + bob, 10, 6, INK)
            cut(-19, 15 + bob, 8, 5, INK)
            cut(-15, 18 + bob, 11, 5, RUST, WINE)
            cut(-9, 20 + bob, 7, 5, COPPER, RUST)
            cut(-12, 20 + bob, 6, 2, HONEY)
            cut(-15, 18 + bob, 5, 2, IVORY)
            cut(-7, 17 + bob, 3, 2, COPPER)
        }

        // A swept double crest, clear turquoise iris and hooked bill.
        val x = if (guard) 0 else 3 + nod
        val z = 22 + bob - nod
        fun face(dx: Int, dz: Int, w: Int, h: Int, top: Int, foot: Int = top) {
            cut(x + dx, z + dz, w, h, top, foot)
        }
        val plume = if (guard) 5 else flick
        face(-10, 9, 11, 6, INK)
        face(-15, 13, 8, 4 + plume, INK)
        face(-18, 15 + plume, 7, 4, INK)
        face(-6, 13, 6, 6 + plume, INK)
        face(-14, 14, 5, 3 + plume, HONEY, COPPER)
        face(-9, 11, 7, 3, HONEY, COPPER)
        face(-5, 14, 4, 3 + plume, IVORY, HONEY)
        face(-7, 1, 16, 11, INK)
        face(-4, 0, 11, 14, INK)
        face(-5, 3, 12, 8, COPPER, RUST)
        face(-3, 10, 9, 2, HONEY)
        face(-4, 1, 9, 4, IVORY, COPPER)
        face(-7, 3, 5, 3, WINE)
        face(-3, 5, 11, 5, INK)
        face(0, 3, 7, 5, INK)
        if (guard || t !in 176..180) {
            face(1, 4, 5, 5, EYE, JADE)
            face(3, if (nod > 0) 4 else 5, 2, 3, INK)
            face(1, 7, 2, 2, 0xffffffff.toInt())
        } else face(1, 5, 5, 1, IVORY)
        if (guard) face(0, 8, 4, 2, RUST)
        face(8, 4, 5, 5, INK)
        face(10, 2, 4, 5, INK)
        face(8, 6, 4, 2, HONEY)
        face(10, 4, 3, 2, COPPER)
    }
}
