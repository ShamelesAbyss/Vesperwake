package com.shamelessabyss.vesperwake.core

/** Deterministic presentation-only sway for Vitrial Steppe tufts; it never mutates terrain or weather. */
object SteppeTuftSway {
    const val PERIOD_TICKS = 48L
    const val MAX_ANGLE_DEGREES = 4.25

    /**
     * A small coordinate-stable lean. Disabled, invalid, or reduced-motion frames are exactly static.
     * [fraction] is a finite draw interpolation in `[0, 1]`; the tick source is the authoritative world clock.
     */
    fun angleDegrees(
        clockTicks: Long,
        fraction: Double,
        worldX: Int,
        worldY: Int,
        variant: Int,
        enabled: Boolean,
    ): Float {
        if (!enabled || clockTicks < 0L || variant !in 0..3) return 0f
        val subTick = if (fraction.isFinite()) fraction.coerceIn(0.0, 1.0) else 0.0
        var key = worldX.toLong() * -7046029254386353131L xor
            worldY.toLong() * -4658895280553007687L xor (variant.toLong() * -7723592293110705685L)
        key = (key xor (key ushr 30)) * -4658895280553007687L
        key = (key xor (key ushr 27)) * -7723592293110705685L
        key = key xor (key ushr 31)
        val offset = Math.floorMod(key, PERIOD_TICKS).toDouble()
        val tickPhase = Math.floorMod(clockTicks, PERIOD_TICKS).toDouble()
        val phase = ((tickPhase + offset + subTick) % PERIOD_TICKS) / PERIOD_TICKS
        return (StrictMath.sin(phase * 2.0 * StrictMath.PI) * MAX_ANGLE_DEGREES).toFloat()
    }
}
