// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/** Signed-world, backdrop-only mineral curtains; no change to tile truth or collectibility. */
object CavernCurtain {
    const val MIN_TILE_PIXELS = 15f

    /** Nonzero packed design only under a real solid roof, in cave air. */
    fun style(x: Int, y: Int, datum: Int, air: Boolean, solidRoof: Boolean): Int {
        if (!air || !solidRoof || y.toLong() - datum !in 9L..44L) return 0
        // Integer wrap makes negative-world columns just as stable as positive ones.
        var h = x * 0x45d9f3b + y * -0x61c88647
        h = (h xor (h ushr 16)) * 0x45d9f3b
        h = h xor (h ushr 16)
        return if ((h and 7) < 2) ((h ushr 3) and 4095) + 1 else 0
    }

    fun center(style: Int) = .36f + ((style - 1) and 7) * .038f
    fun halfWidth(style: Int) = .12f + (((style - 1) ushr 3) and 7) * .015f
    fun length(style: Int) = .36f + (((style - 1) ushr 6) and 7) * .061f
    fun bias(style: Int) = ((((style - 1) ushr 9) and 3) - 1.5f) * .038f
    fun pearl(style: Int) = ((style - 1) and 2048) != 0
}
