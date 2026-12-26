// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/**
 * Additional WLF1 actors on the same WorldLane tick as the advertised WLD1
 * focus. This is an immutable frame copy. It never extrapolates motion or
 * preserves an expired pose across viewport changes or session boundaries.
 */
internal class WildScene private constructor(private val rows: IntArray, private val count: Int, val focusMark: Int, val focusYoung: Boolean) {
    companion object {
        private const val WLF1 = 0x574c4631
        private const val STRIDE = 9
        private const val PAGES = 5
        private const val YOUNG = 0x10000
        fun bodySize(u: Float, young: Boolean) = if (young) u * .70f else u
        private val EMPTY = IntArray(0)

        // WLF1 words 7 and 8 are the immutable home cell. A cosmetic
        // mark never identifies an actor for gameplay, targeting or saves.
        private fun mark(x: Int, y: Int): Int {
            val n = (x * 0x1e35a7bd) xor (y * 0x42b73829)
            val h = (n xor (n ushr 15)) * 0x045d9f3b
            return 1 + ((h xor (h ushr 16)) and 0x7fff)
        }

        fun read(rt: EidolithNativeRuntime?, sid: Long, wild: IntArray?): WildScene? {
            if (rt == null || sid <= 0 || wild == null || wild.size != 28 || wild[0] != 0x574c4431) return null
            val p = IntArray(28)
            var n = 0
            var focusMark = 0
            var focusYoung = false
            var rows: IntArray? = null
            for (page in 0 until PAGES) {
                if (rt.waterRoad(sid, page, 0, WLF1, p) != 0 || p[0] != WLF1) return null
                for (j in 1 until p.size step STRIDE) {
                    val kind = p[j]
                    if (kind !in 1..43 || abs(p[j + 3]) != 1 || p[j + 6] !in 0..239) continue
                    // WLD1 already submits this exact actor, including the bank
                    // pair. The HUD focus can change independently of the pose.
                    if (kind == wild[1] && p[j + 1] == wild[2] && p[j + 2] == wild[3]) {
                        if (focusMark == 0 && kind >= 4 && p[j + 4] in 0..12) {
                            focusMark = mark(p[j + 7], p[j + 8])
                            focusYoung = (p[j + 5] and YOUNG) != 0
                        }
                        continue
                    }
                    if (rows == null) rows = IntArray(STRIDE * 3 * PAGES)
                    p.copyInto(rows, n, j, j + STRIDE)
                    n += STRIDE
                }
            }
            return if (n == 0 && focusMark == 0) null else WildScene(rows ?: EMPTY, n, focusMark, focusYoung)
        }
    }

    fun draw(b: LumenQuadBatch, mx: Float, my: Float, cx: Double, cy: Double, u: Float, animate: Boolean) {
        if (u <= 0f) return
        for (j in 0 until count step STRIDE) {
            val kind = rows[j]
            val dir = rows[j + 3]
            val x = mx + ((rows[j + 1] / 16.0 - cx) * u).toFloat()
            val y = my + ((rows[j + 2] / 16.0 - cy) * u).toFloat()
            if (x !in -4*u..(2*mx+4*u) || y !in -4*u..(2*my+4*u)) continue
            val start = b.count
            if (start >= b.maxQuads) return
            val phase = if (animate || kind > 3) rows[j + 6].toFloat() else 0f
            // Only revision 3 packs age. Revision 2 carries the other bank animal here.
            val young = kind >= 4 && rows[j + 4] in 0..12 && (rows[j + 5] and YOUNG) != 0
            val size = bodySize(u, young)
            b.rect(x, y + (u - size) * .5f, size, phase, 0, 8)
            if (b.count == start) return
            val i = start * 16
            b.floats[i + 4] = kind.toFloat()
            b.floats[i + 5] = dir.toFloat()
            b.floats[i + 6] = rows[j + 4].toFloat()
            b.floats[i + 7] = (if (young) rows[j + 5] and YOUNG.inv() else rows[j + 5]).toFloat()
            b.floats[i + 8] = if (animate) 1f else 0f
            b.floats[i + 9] = Math.floorMod(rows[j + 1] * dir, 16).toFloat()
            if (kind >= 4 && rows[j + 4] in 0..12)
                b.floats[i + 10] = mark(rows[j + 7], rows[j + 8]).toFloat()
            if (young) b.floats[i + 12] = 1f
            b.floats[i + 15] = when {
                kind <= 3 -> 1f
                kind == 18 && rows[j + 4] == 13 -> 2f
                else -> 3f
            }
        }
    }
}
