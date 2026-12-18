// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import com.shamelessabyss.vesperwake.core.CaveStrata
import com.shamelessabyss.vesperwake.core.RegionClimate
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.StrataWindow

/** Pixel proof of the production cave painter on Android; not a gameplay capture. */
internal fun verifyCaveFossilCanvas() {
    val band = 3
    val anchor = (-22 until -11).single { CaveFossilLayout.visible(it, band) }
    val world = Sandbox.begin(0L)
    val slices = StrataWindow()
    val painter = CaveStrataPainter()
    val depth = CaveFossilLayout.depth(anchor, band)
    val background = CaveStrata.color(RegionClimate.at(anchor), band)

    fun pixels(first: Int, columns: Int, unit: Int): IntArray {
        val slice = checkNotNull(slices.sample(world, first, columns))
        val cropColumn = anchor - first
        check(cropColumn in 0 until columns)
        val bitmap = Bitmap.createBitmap(columns * unit, unit * 2, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            val checkpoint = canvas.saveCount
            val center = slice.elevation(cropColumn) + depth
            painter.draw(canvas, slice, 0f, (1f - center) * unit, unit.toFloat())
            check(canvas.saveCount == checkpoint)
            return IntArray(2 * unit * unit).also {
                bitmap.getPixels(it, 0, unit, cropColumn * unit, 0, unit, 2 * unit)
            }
        } finally {
            bitmap.recycle()
        }
    }

    check(pixels(anchor - 1, 3, 18).all { it == background }) { "Fossil leaked beneath zoom cutoff" }
    check(pixels(anchor - 1, 3, 19).any { it != background }) { "Fossil invisible at zoom cutoff" }
    val unit = 32
    val reference = pixels(anchor - 1, 3, unit)
    val changed = reference.indices.filter { reference[it] != background }
    check(changed.size >= 20) { "Fossil silhouette missing" }
    fun rgbSum(pixel: Int) = ((pixel ushr 16) and 255) + ((pixel ushr 8) and 255) + (pixel and 255)
    check(changed.any { rgbSum(reference[it]) < rgbSum(background) }) { "Fossil relief shadow missing" }
    check(changed.any { rgbSum(reference[it]) > rgbSum(background) }) { "Fossil ribs missing" }
    check(changed.all { val x = it % unit; val y = it / unit; x in 1 until unit - 1 && y in unit / 3 until unit * 5 / 3 }) {
        "Fossil crossed its world-tile envelope"
    }
    check(reference.contentEquals(pixels(anchor - 1, 3, unit))) { "Cached redraw changed the fossil" }
    check(reference.contentEquals(pixels(anchor, 2, unit))) { "Camera pan changed the fossil" }
}
