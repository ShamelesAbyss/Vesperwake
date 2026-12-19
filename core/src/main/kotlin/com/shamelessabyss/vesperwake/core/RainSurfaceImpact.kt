package com.shamelessabyss.vesperwake.core

/** Stable, sparse cosmetic timing for rain contacting an exposed surface tile. */
object RainSurfaceImpact {
    private const val PERIOD = 24
    private const val ACTIVE_TICKS = 5

    /** Returns a 0..4 splash age, or -1 when this cell is idle/ineligible. */
    fun frame(clockTicks: Long, worldX: Int, worldY: Int, eligible: Boolean): Int {
        if (!eligible) return -1
        var hash = worldX * 0x1f123bb5 xor worldY * 0x159a55e5 xor 0x6d2b79f5
        hash = (hash xor (hash ushr 16)) * 0x45d9f3b
        hash = (hash xor (hash ushr 16)) * 0x45d9f3b
        hash = hash xor (hash ushr 16)
        // Only one in four exposed tiles splashes, preventing a continuous bright rim.
        if (hash and 3 != 0) return -1
        val offset = (hash ushr 8) and (PERIOD - 1)
        val tick = Math.floorMod(clockTicks, PERIOD.toLong()).toInt()
        val age = (tick + offset) % PERIOD
        return if (age < ACTIVE_TICKS) age else -1
    }
}
