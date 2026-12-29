// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** An unscaled screenshot crop around Sedge, from one to just over two tiles
 * above the floor. Match the amber binding, its mast and the flax fish in
 * cloth on one side. Neither the watch receipt nor the Hero's float suffices. */
internal object BankwatchWitness {
    private fun amber(c: Int) = (c ushr 16 and 255) >= 244 &&
        (c ushr 8 and 255) in 168..190 && (c and 255) in 30..54

    private fun flax(c: Int) = (c ushr 16 and 255) >= 240 &&
        (c ushr 8 and 255) in 222..250 && (c and 255) in 161..191

    private fun cloth(c: Int) = (c ushr 16 and 255) >= 218 &&
        (c ushr 8 and 255) in 121..190 && (c and 255) in 30..99

    private fun shaft(c: Int) = (c ushr 16 and 255) in 198..248 &&
        (c ushr 8 and 255) in 110..174 && (c and 255) in 80..126

    fun visible(pixels: IntArray, width: Int, height: Int): Boolean {
        if (width < 14 || height < 14 || width.toLong() * height != pixels.size.toLong()) return false
        for (y in 7 until height - 5) {
            val row = y * width
            var x = 0
            while (x < width) {
                if (!amber(pixels[row + x])) {
                    x++
                    continue
                }
                val start = x
                while (x < width && amber(pixels[row + x])) x++
                // Five painted pixels at 32 px per tile. Read the bottom of
                // the binding so the scale follows the device and camera.
                val band = x - start
                if (band !in 3..8 || y + band * 2 >= height) continue
                val mid = start + band / 2
                if (amber(pixels[row + width + mid])) continue
                for (pole in mid - 1..mid + 1) {
                    var stem = 0
                    for (dy in 1..2 * band) if (shaft(pixels[row + dy * width + pole])) stem++
                    if (stem < 2 * band - 1) continue
                    // The fish and both of its amber margins must share a
                    // scanline. Ignore the thin flax stripe along the top.
                    for (dir in -1..1 step 2) for (dy in band - 1..minOf(y, 2 * band + 2)) {
                        val line = row - dy * width
                        var hem = false
                        var fish = 0
                        var body = false
                        for (dx in band..5 * band + 2) {
                            val col = pole + dx * dir
                            if (col !in 0 until width) break
                            val c = pixels[line + col]
                            if (cloth(c)) {
                                if (body && fish >= maxOf(3, band - 1)) return true
                                hem = true
                                fish = 0
                                body = false
                            } else if (hem && flax(c)) {
                                fish++
                                val p = line + col
                                if (dx >= band * 3 / 2 && line >= width &&
                                    (flax(pixels[p + width]) || flax(pixels[p - width]))) {
                                    for (up in 1..minOf(band, y - dy)) {
                                        val above = pixels[p - up * width]
                                        if (cloth(above)) body = true
                                        if (!flax(above)) break
                                    }
                                }
                            } else if (hem && (c and 0xffffff) == 0xac4447) {
                                // Single oxide eye crosses the centre row.
                                continue
                            } else {
                                hem = false
                                fish = 0
                                body = false
                            }
                        }
                    }
                }
            }
        }
        return false
    }
}
