// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The east float on the seed 12 bank. Match the painted tip above its two
 * ripples, so an unrelated gold glint cannot prove the visible bite. */
internal object RodWitness {
    fun visible(pixels: IntArray, width: Int, height: Int, bite: Boolean): Boolean {
        val accent = if (bite) 0xffb155 else 0x87eec4
        for (y in 4 until height) {
            var left = width
            var right = -1
            var count = 0
            for (x in 0 until width) if (pixels[y * width + x] and 0xffffff == accent) {
                left = minOf(left, x)
                right = x
                count++
            }
            if (count < 6 || right - left <= count) continue
            val middle = (left + right) / 2
            var cap = 0
            for (row in maxOf(0, y - 16)..y - 3) {
                for (col in middle - 1..middle + 1) {
                    if (pixels[row * width + col] and 0xffffff == accent) cap++
                }
            }
            if (cap >= 4) return true
        }
        return false
    }
}
