// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.floor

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

    // BAN1 owns the post. The current field may only veto the extra
    // stride. Use the same un-interpolated strata origin as RootsPanel.soil.
    private fun room(bank: Int, dir: Int, y: Int, tiles: IntArray?, field: ByteArray?,
                     left: Int, top: Int, cols: Int, faces: IntArray?, px: Double, py: Double): Boolean {
        if (tiles == null || field == null || faces?.size != 112 || cols !in 2..128 ||
            tiles.size % cols != 0 || tiles.size / cols !in 3..128 || field.size != 2 * tiles.size ||
            !px.isFinite() || !py.isFinite()) return false
        val row = y - top
        val r = y - floor(py).toInt() + 12
        if (row !in 2 until tiles.size / cols || r !in 2..27) return false
        for (step in 0..1) {
            val x = bank - step * dir
            val col = x - left
            val c = x - floor(px).toInt() + 8
            if (col !in 0 until cols || c !in 0..15) return false
            val foot = row * cols + col
            val bed = field[foot].toInt() and 255
            // Reject loose sand, masked ore and any missing strata page.
            val floorFace = (faces[c * 7 + r / 4] ushr (8 * (r % 4))) and 255
            if (tiles[foot] !in 1..3 || (bed and 7) != tiles[foot] ||
                (bed ushr 3) !in 0..5 || (bed ushr 3) in 1..2 ||
                floorFace !in 1..14 || floorFace == 9) return false
            for (up in 1..2) {
                val at = foot - up * cols
                val j = r - up
                val face = (faces[c * 7 + j / 4] ushr (8 * (j % 4))) and 255
                // Water is air in the collision tiles. Check both field
                // planes and the packed wall, lintel and deck marks too.
                if (tiles[at] != 0 || field[at].toInt() != 0 ||
                    field[tiles.size + at].toInt() and 120 != 0 ||
                    (face != 0 && face !in 15..17)) return false
            }
        }
        return true
    }

    // Journal portraits have no shoreline raster. Keep the original framing.
    fun draw(b: LumenQuadBatch, home: Homestead?, mx: Float, my: Float, cx: Double, cy: Double,
             u: Float, animate: Boolean, heroX: Double, heroY: Double, tick: Long) =
        draw(b, home, mx, my, cx, cy, u, animate, heroX, heroY, tick, null, null, 0, 0, 0, null, heroX, heroY)

    fun draw(b: LumenQuadBatch, home: Homestead?, mx: Float, my: Float, cx: Double, cy: Double,
             u: Float, animate: Boolean, heroX: Double, heroY: Double, tick: Long,
             tiles: IntArray?, field: ByteArray?, left: Int, top: Int,
             cols: Int, faces: IntArray?, pxWorld: Double, pyWorld: Double) {
        if (home == null || abs(home.bankOffset) !in 2..6 || home.bankStage !in 0..2 ||
            home.boards !in 1..6 || !b.artReady || !b.canFitScene(LIMIT) ||
            u !in 1f..2048f || !mx.isFinite() || !my.isFinite() || mx <= 0f || my <= 0f) return
        val bank = home.x + home.bankOffset
        val dir = if (home.bankOffset > 0) 1 else -1
        val ox = mx + (bank + .5 - cx).toFloat() * u
        val oy = my + (home.y - cy).toFloat() * u
        if (!(ox + u / 2 > 0 && ox - u / 2 < mx * 2 && oy > 0 && oy - 2 * u < my * 2)) return

        // Let the visitor pass while keeping the creel, loom and signal on
        // their exact bank. Position owns this gesture even at reduced motion.
        val distance = maxOf(abs(heroX - bank - .5), abs(heroY - home.y + .72))
        val back = if (distance < .75 && room(bank, dir, home.y, tiles, field, left, top, cols,
                faces, pxWorld, pyWorld)) ((.75 - distance) * 64 + .5).toInt().coerceIn(0, 32) else 0
        val px = u / 32
        fun post(x: Int, z: Int, w: Int, h: Int, top: Int, foot: Int = top) {
            val l = if (dir > 0) x else -x - w
            b.gradient(ox + l * px, oy - (z + h) * px, ox + (l + w) * px, oy - z * px, top, foot)
        }
        fun cut(x: Int, z: Int, w: Int, h: Int, top: Int, foot: Int = top) =
            post(x - back, z, w, h, top, foot)
        val t = if (animate) (tick.coerceAtLeast(0) % 240).toInt() else 50
        val idle = home.bankStage == 0
        val bite = home.bankStage == 2
        val shuttle = abs(t % 60 - 30) / 6
        // Rise from the creel as the visitor closes the last stride. The
        // pose depends on position, even when idle animation is disabled.
        // Leave the signal above the eye and the post fixed to the bank.
        val stand = ((1.25 - distance) * 32 + .5).toInt().coerceIn(0, 24)
        val seated = if (bite) 21 else if (idle && shuttle == 0) 16 else 17
        val rise = (((if (bite) 37 else 41) - seated) * stand + 12) / 24
        // Stay tall until the hat clears the Hero's helmet. Settle onto
        // both boots for the handoff rather than stretching the legs.
        val landing = (back - 20).coerceAtLeast(0)
        val lift = rise - if (bite) landing * 2 / 3 else landing
        val step = lift * 2 / 3
        val lean = (stand + 1) / 3 - back / 4
        val waist = lean / 2
        val collar = seated + lift + if (t % 80 < 29 && !(bite && stand == 24)) 1 else 0

        // A tarred creel with two bands of willow and a spare spool.
        post(-16, 0, 27, 2, 0x9713152b.toInt())
        post(-15, 1, 13, 9, INK)
        post(-14, 2, 11, 7, CLAY, PLUM)
        post(-15, 4, 13, 1, PLUM)
        post(-12, 2, 2, 7, PEACH, OXIDE)
        post(-16, 8, 15, 2, AMBER, OXIDE)
        cut(-1, 0, 9, 9, INK)
        cut(-3, 6, 9, 6 + step, INK)
        cut(-1, 7, 6, 4 + step, PLUM, TIDE)
        cut(1, 2, 4, 6, OXIDE, PLUM)
        cut(1, 2, 6, 2, PEACH, OXIDE)
        if (back < 20) cut(1, 6, 4, 1, CLAY)
        if (step > 1) {
            // Lower the rear boot from the creel onto the proven dry floor.
            val drop = back * 10 / 32
            cut(-11, 10 - drop, 9, step + drop, INK)
            cut(-9, 10 - drop, 6, step + drop - 1, OXIDE, TIDE)
            if (back >= 20) cut(-9, 12 - drop, 7, 2, PEACH, OXIDE)
        }

        // Waxed oilcloth with two foam stripes and a coral sash.
        val hem = 8 + step
        cut(-14 + waist, hem, 17 + lean - waist, collar - hem + 2, INK)
        cut(-12 + waist, hem + 1, 13 + lean - waist, collar - hem, TEAL, TIDE)
        cut(-12 + waist, hem + 1, 12 + lean - waist, 1, JADE)
        cut(-11 + waist, hem + 3, 3, 4, TIDE)
        cut(-12 + lean, collar - 3, 13, 2, JADE, TEAL)
        cut(-15 + lean, collar - 7, 3, 7, OXIDE, PLUM)
        cut(-15 + lean, collar - 4, 3, 1, AMBER)
        cut(-13 + lean, collar - 1, 15, 3, CLAY, OXIDE)

        // The ferry folk pin a split reed to a broad, upturned rain hat.
        // Sedge's earring is a tiny brass net weight.
        cut(lean - 12, collar + 2, 15, 10, INK)
        cut(lean - 7, collar + 3, 9, 8, PEACH, CLAY)
        cut(lean - 12, collar + 5, 6, 5, PLUM, INK)
        cut(lean - 13, collar + 3, 3, 5, OXIDE, PLUM)
        cut(lean - 10, collar + 2, 2, 4, AMBER, CLAY)
        cut(lean - 10, collar + 4, 2, 1, FLAX)
        cut(lean - 2, collar + 6, 2, if (t in 193..197) 1 else 3, INK)
        cut(lean - 7, collar + 4, 2, 1, CLAY)
        cut(lean, collar + 5, 3, 2, PEACH)
        val brim = collar + 10
        // The reed folds back against the crown as Sedge leans toward the line.
        val fold = (brim - 45).coerceAtLeast(0)
        val crown = 9 - fold / 2
        cut(lean - 16, brim, 24, 3, INK)
        cut(lean - 15, brim + 1, 22, 2, FLAX, CLAY)
        cut(lean - 13, brim + 3, 17, 3, TEAL, TIDE)
        val band = minOf(6, crown - 1)
        cut(lean - 11, brim + band, 12, crown - band, JADE, TEAL)
        cut(lean - 9, brim + crown, 7, 1, SILK)
        cut(lean - 12, brim + 3, 16, 1, OXIDE)
        cut(lean - 10, brim + 2, 4, 4, FLAX, CLAY)
        cut(lean - 9, brim + 3, 2, 2, OXIDE)
        cut(lean - 13 - fold, brim + 6 - fold / 2, 3 + fold, 5 - fold / 2, JADE, TEAL)
        cut(lean - 15 - fold, brim + 10 - fold, 3, 4, SILK, JADE)
        cut(lean - 10 - fold, brim + 8 - fold, 2 + fold, 5, JADE, TEAL)

        if (idle) {
            // Weave the white shuttle through two rows of turquoise knots.
            post(4, 2, 12, 12, TIDE, INK)
            for (i in 0..1) for (j in 0..1) {
                val x = 4 + i * 6
                val z = 2 + j * 6
                post(x, z + 2, 2, 2, TEAL)
                post(x + 2, z, 2, 2, JADE)
                post(x + 2, z + 4, 2, 2, JADE)
                post(x + 4, z + 2, 2, 2, TEAL)
            }
            post(3, 13, 13, 2, FLAX, CLAY)
            post(13, 12, 3, 5, AMBER, OXIDE)
        } else {
            // The short blue winding fork doubles as a signal mast. The
            // swallowtail opens only on a confirmed bite, even at rest.
            val top = if (bite) 60 else 29 + rise / 3 + abs(t % 48 - 24) / 8
            post(10, 0, 4, top, INK)
            post(11, 1, 2, top - 2, PEACH, OXIDE)
            post(9, top - 2, 6, 3, FLAX, CLAY)
            if (bite) {
                val wave = (t % 40) / 5
                post(9, 56, 5, 2, FLAX)
                for (i in 0..3) {
                    val z = 47 + abs((wave + i) % 8 - 4)
                    val x = 6 - 5 * i
                    post(x, z, 5, 10, OXIDE, PLUM)
                    post(x, z + 2, 5, 7, AMBER, CLAY)
                    post(x, z + 9, 5, 1, FLAX)
                }
                val tips = 47 + abs((wave + 3) % 8 - 4)
                post(-14, tips - 1, 5, 3, CLAY, OXIDE)
                post(-12, tips + 2, 3, 2, AMBER, CLAY)
                post(-14, tips + 8, 5, 3, FLAX, AMBER)
                post(-12, tips + 6, 3, 2, AMBER)
                // A white catch on the cloth, swimming inland.
                val fish = 50 + abs((wave + 2) % 8 - 4)
                post(-6, fish + 1, 8, 2, FLAX)
                post(-4, fish, 4, 4, FLAX)
                post(-4, fish + 2, 1, 1, OXIDE)
                post(2, fish, 2, 4, FLAX)
                post(9, 47, 5, 2, AMBER)
                post(10, 59, 4, 4, FLAX, AMBER)
            } else {
                post(8, top - 12, 8, 9, TIDE)
                post(9, top - 11, 6, 7, JADE, TEAL)
                post(8, top - 8, 8, 1, SILK)
                post(9, top - 13, 6, 2, FLAX, CLAY)
            }
        }

        val wrist = if (idle) 3 + shuttle + waist else 10 - back / 8
        val hand = when {
            bite -> 20 + abs(t % 40 - 20) / 6
            !idle -> 14 + abs(t % 48 - 24) / 8
            else -> 9 + abs(t % 30 - 15) / 3 + waist
        } + if (idle) step else step / 2
        val elbow = minOf(hand + 1, (collar - 5 + hand) / 2 - 2)
        cut(waist - 8, elbow, 9, collar - elbow - 1, INK)
        cut(waist - 7, elbow + 1, 7, collar - elbow - 3, TEAL, TIDE)
        cut(waist - 4, elbow - 1, 9, 6, INK)
        cut(waist - 3, elbow, 7, 4, TEAL, TIDE)
        cut(lean - 6, collar - 3, 4, 1, JADE)
        cut(waist + 1, elbow, wrist + 2 - waist, hand + 4 - elbow, INK)
        cut(waist + 2, elbow + 1, wrist - waist, hand + 2 - elbow, TEAL, TIDE)
        cut(waist + 2, hand + 2, wrist - waist - 2, 1, JADE)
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
