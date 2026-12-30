// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Desktop and Android checks for the actual unscaled pause art. */
internal object PauseSealChecks {
    @JvmStatic fun main(args: Array<String>) {
        verify()
        println("PAUSE_SEALS_PASS ${PauseSeal.entries.size} distinct 20x20 glyphs")
    }

    fun verify() {
        val seals = PauseSeal.entries
        check(seals.size == 18)
        val gallery = seals.map { it.pixels() }
        for ((i, seal) in seals.withIndex()) {
            val pixels = gallery[i]
            check(pixels.size == 400) { seal }
            check(pixels.all { it == 0 || it ushr 24 == 255 }) { "Partial alpha in $seal" }
            val ink = pixels.indices.filter { pixels[it] != 0 }
            check(ink.size in 90..270) { "Check coverage for $seal" }
            val xs = ink.map { it % 20 }
            val ys = ink.map { it / 20 }
            for (axis in listOf(xs, ys)) {
                check(axis.min() >= 1 && axis.max() <= 18 && axis.max() - axis.min() >= 13) { seal }
            }
            // Enough high-value detail to survive a dark background at 1x.
            check(ink.count { bright(pixels[it]) } >= 52) { "Too little light on $seal" }
            val copy = seal.pixels()
            copy.fill(0)
            check(pixels.contentEquals(seal.pixels())) { "Caller changed $seal" }
            for (j in 0 until i) {
                val other = gallery[j]
                val silhouette = pixels.indices.count { (pixels[it] == 0) != (other[it] == 0) }
                check(silhouette >= 20 && pixels.indices.count { pixels[it] != other[it] } >= 110) {
                    "$seal too close to ${seals[j]}"
                }
            }
        }
    }

    private fun bright(argb: Int): Boolean {
        val r = argb ushr 16 and 255
        val g = argb ushr 8 and 255
        val b = argb and 255
        return 2126 * r + 7152 * g + 722 * b >= 145 * 10000
    }
}
