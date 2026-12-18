// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import com.shamelessabyss.vesperwake.core.BiomeSkyline
import kotlin.math.abs

/** Real Android Canvas output of the production backdrop; not a gameplay screenshot. */
internal fun verifySkylineRidgeCanvas() {
    val width = 192 // Exact integer spacing for 64 path knots.
    val height = 256
    val sky = 0xff0d0d18.toInt()
    val safeRows = 112 // Above plants; clouds remain fixed for both renders.
    val forward = 24.1875
    val backward = forward - width / 2.0 // Common period for 2/4/6 ridge speeds.
    val painter = SkylinePainter()

    fun render(biome: BiomeSkyline, camera: Double): IntArray {
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            image.eraseColor(sky)
            val canvas = Canvas(image)
            val before = canvas.saveCount
            painter.draw(canvas, width, height, biome, camera, daylight = 1f, ticks = 0L)
            check(canvas.saveCount == before) { "Skyline leaked its Canvas transform or clip" }
            return IntArray(width * safeRows).also {
                image.getPixels(it, 0, width, 0, 0, width, safeRows)
            }
        } finally {
            image.recycle()
        }
    }

    fun solidFarBand(biome: BiomeSkyline): Int {
        val swatch = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        try {
            swatch.eraseColor(sky)
            val ink = Paint().apply {
                color = if (biome == BiomeSkyline.LANTERNFEN) 0xff4b435d.toInt() else 0xff3c5865.toInt()
                alpha = 190
            }
            Canvas(swatch).drawRect(0f, 0f, 1f, 1f, ink)
            return swatch.getPixel(0, 0)
        } finally {
            swatch.recycle()
        }
    }

    for (biome in BiomeSkyline.entries) {
        val positive = render(biome, forward)
        val negative = render(biome, backward)
        check(positive.contentEquals(negative)) { "$biome changed across equivalent signed fractional offsets" }
        // The pixel centers straddle the period junction at x=143.625.
        val left = (width - forward * 2).toInt()
        fun firstRidge(x: Int): Int = (75..104).first { positive[it * width + x] != sky }
        val delta = abs(firstRidge(left) - firstRidge(left + 1))
        check(delta <= 3) { "$biome jumps $delta pixels across the wrap" }
        val swatch = solidFarBand(biome)
        check(swatch != sky)
        for (y in 104..105) for (x in left - 3..left + 4) {
            check(positive[y * width + x] == swatch) { "$biome has a coverage seam at $x,$y" }
        }
    }
}
