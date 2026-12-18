// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.shamelessabyss.vesperwake.core.CaveStrata
import kotlin.math.abs

/** Mineralized fan fossils engraved into the back wall, not ore or light. */
internal class CaveFossilRelief {
    private val shadows = Path()
    private val ribs = Path()
    private val shadowInk = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x3b0a0916 }
    private val ribInk = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x357e8a9d
        style = Paint.Style.STROKE
        strokeWidth = .041f
        strokeCap = Paint.Cap.ROUND
    }
    fun rewind() {
        shadows.rewind()
        ribs.rewind()
    }
    fun append(index: Int, column: Int, elevation: Int) {
        for (band in 2..3) {
            if (!CaveFossilLayout.visible(column, band)) continue
            val x = index + .5f
            val y = elevation + CaveFossilLayout.depth(column, band)
            val lean = CaveFossilLayout.lean(column, band)
            val pivot = x + lean * .42f
            shadows.moveTo(x - lean, y + .50f)
            shadows.quadTo(x - .43f, y + .15f, pivot - .40f, y - .24f)
            shadows.quadTo(pivot - .24f, y - .47f, pivot, y - .44f)
            shadows.quadTo(pivot + .23f, y - .45f, pivot + .40f, y - .22f)
            shadows.quadTo(x + .38f, y + .17f, x - lean, y + .50f)
            shadows.close()
            for (rib in -2..2) {
                val spread = rib * .15f
                val crest = y - .38f + abs(rib) * .047f
                ribs.moveTo(x - lean, y + .37f)
                ribs.quadTo(x + spread * .24f, y + .05f, pivot + spread, crest)
            }
            ribs.moveTo(pivot - .29f, y - .15f)
            ribs.quadTo(pivot, y - .26f, pivot + .29f, y - .15f)
        }
    }
    fun draw(canvas: Canvas, tile: Float) {
        if (tile < 19f || shadows.isEmpty) return
        canvas.drawPath(shadows, shadowInk)
        canvas.drawPath(ribs, ribInk)
    }
}

/** World coordinates keep the placement stable under panning and viewport resizing. */
internal object CaveFossilLayout {
    private const val STRIDE = 11

    fun visible(column: Int, band: Int): Boolean =
        band in 2..3 && Math.floorMod(column, STRIDE) ==
            Math.floorMod(mix(Math.floorDiv(column, STRIDE), band), STRIDE)

    fun depth(column: Int, band: Int): Float {
        val top = CaveStrata.depth(band)
        val floor = minOf(CaveStrata.depth(band + 1), top + 24)
        val fraction = ((mix(column, band) ushr 9) and 255) / 255f
        return top + 2f + (floor - top - 4f) * fraction
    }

    fun lean(column: Int, band: Int): Float =
        (((mix(column, band) ushr 23) and 7) - 3.5f) * .041f

    private fun mix(column: Int, band: Int): Int {
        var bits = column xor (band * -1640531527) xor 0x4f57_2219
        bits = (bits xor (bits ushr 16)) * -2048144789
        bits = (bits xor (bits ushr 13)) * -1028477387
        return bits xor (bits ushr 16)
    }
}
