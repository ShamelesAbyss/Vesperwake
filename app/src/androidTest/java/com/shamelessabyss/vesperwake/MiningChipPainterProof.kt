package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.shamelessabyss.vesperwake.core.Tile

/** Detached bitmap check. Does not exercise gameplay or attest Android runtime until run there. */
internal fun verifyMiningChipPainter() {
    val image = Bitmap.createBitmap(250, 250, Bitmap.Config.ARGB_8888)
    try {
        val canvas = Canvas(image)
        val paint = MiningChipPainter()
        val stack = canvas.saveCount
        fun draw(material: Tile = Tile.MOSS, age: Float = 4f, limit: Int = 6,
                 salt: Int = -2438, x: Float = 80f, y: Float = 80f, tile: Float = 84f): IntArray {
            image.eraseColor(Color.TRANSPARENT)
            paint.draw(canvas, x, y, tile, material, age, limit, salt)
            check(canvas.saveCount == stack)
            return IntArray(250 * 250).also { image.getPixels(it, 0, 250, 0, 0, 250, 250) }
        }
        val palettes = listOf(Tile.MOSS, Tile.EARTH, Tile.STONE, Tile.LUMEN)
        val rasters = palettes.map { draw(material = it) }
        val alphas = rasters.map { raster -> raster.map { Color.alpha(it) } }
        check(alphas.indices.all { first ->
            (first + 1 until alphas.size).all { second -> !alphas[first].contentEquals(alphas[second]) }
        }) // Cadence, silhouette, and trajectory vary by material.
        check(rasters.map { raster -> raster.first { Color.alpha(it) >= 100 } }.distinct().size == 4)
        check(rasters.first().contentEquals(draw()))
        check(!rasters.first().contentEquals(draw(salt = 997501)))
        check(rasters.first().contentEquals(draw(limit = Int.MAX_VALUE)))
        check(!rasters.first().contentEquals(draw(limit = 1)))
        val start = draw(age = 0f, limit = 1)
        check(start.count { Color.alpha(it) > 0 } > 10)
        check(start.indices.all { Color.alpha(start[it]) == 0 || (it % 250 in 80..163 && it / 250 in 80..163) })
        // Peak single-chip opacity falls without requiring total coverage to fall at every subpixel.
        val peaks = listOf(0f, 4f, 8f, 12f, 15f).map { age ->
            draw(age = age, limit = 1).maxOf { Color.alpha(it) }
        }
        check(peaks.zipWithNext().all { (before, after) -> before > after })
        for (age in listOf(0f, 2f, 4f, 7f, 10f, 12f, 14f, 15f)) {
            val raster = draw(age = age)
            check(raster.indices.all {
                Color.alpha(raster[it]) == 0 || (it % 250 in 54..190 && it / 250 in 54..190)
            })
        }
        val blanks = listOf(draw(material = Tile.BEDROCK), draw(material = Tile.AIR),
            draw(age = -1f), draw(age = 16f), draw(age = Float.NaN), draw(limit = 0), draw(limit = -1),
            draw(x = Float.POSITIVE_INFINITY), draw(y = Float.NaN), draw(tile = 0f),
            draw(tile = -2f), draw(tile = Float.MAX_VALUE), draw(tile = Float.NaN))
        check(blanks.all { raster -> raster.all { Color.alpha(it) == 0 } })
    } finally {
        image.recycle()
    }
}
