// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*
import kotlin.math.roundToInt

/** Pan the same visible span across a changed raster origin. Only the two
 * outside gutters may disagree. Re-read tile support on every publication. */
fun main() {
    val batch = LumenQuadBatch(1024)
    var cypress = 0
    var fans = 0
    var pans = 0
    var peak = 0
    for (seed in listOf(-764L, 237019L, 1963716225L, 466L)) {
        val world = Sandbox(seed)
        val window = StrataWindow()
        for (span in listOf(20, 38, 74)) {
            val cols = span + 12
            val unit = 24f
            val width = span * 24
            val cells = IntArray(cols * 60)
            fun picture(left: Int, old: Boolean, mine: Boolean = false): List<List<Int>> {
                batch.clear()
                val heights = checkNotNull(window.sample(world, left, cols))
                cells.fill(0)
                if (!mine) for (i in 0 until cols) {
                    val row = heights.elevation(i) + 30
                    if (row in 3..59) cells[row * cols + i] = Tile.MOSS.ordinal
                }
                // Same camera at the instant the next raster is admitted.
                val x = if (old) -7 * unit else -6 * unit
                ClassicVista.fringe(batch, width, 1440, unit, x, 0f, left, -30,
                    cols, cells, heights, seed, .5f, 165)
                check(batch.dropped == 0)
                peak = maxOf(peak, batch.count)
                return buildList {
                    for (i in 0 until batch.count) {
                        val j = 16 * i
                        val data = batch.floats
                        if (data[j + 2] <= 0 || data[j] >= width) continue
                        if (batch.flags[i] == LumenQuadBatch.TEX_SCENE) {
                            val v = (data[j + 5] * 512).roundToInt()
                            if (v == FenArt.CYPRESS.y) { check(data[j + 11] == 1f); cypress++ }
                            if (v == FenArt.WILLOW.y) fans++
                        }
                        add(List(16) { k -> (data[j+k] * 10f).roundToInt() })
                    }
                }
            }
            for (eye in -170..215 step 3) {
                val one = picture(eye, true)
                check(one == picture(eye + 1, false)) { "Pan at $eye on $seed, $span" }
                check(picture(eye + 1, false, true).isEmpty())
                pans++
            }
        }
    }
    check(fans > 0 && cypress > 0 && peak <= 203)
    println("Classic foreground: $pans pans, $cypress opaque cypress and $fans fan samples, $peak peak quads")
}
