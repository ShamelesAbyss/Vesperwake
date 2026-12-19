package com.shamelessabyss.vesperwake.core

import kotlin.math.PI
import kotlin.math.sin

/** Bounded, deterministic display-only motion and cadence for mining receipt particles. */
enum class MiningChipProfile(
    val particleCount: Int,
    val shape: Shape,
    private val halfWidth: Float,
    val heightRatio: Float,
    private val drift: Float,
    private val lift: Float,
    private val gravity: Float,
    private val flutter: Float,
    private val stagger: Float,
) {
    EARTH(4, Shape.EARTH, .115f, .72f, .22f, .15f, .12f, .015f, 1.05f),
    MOSS(6, Shape.MOSS, .078f, .47f, .16f, .62f, .13f, .095f, .42f),
    STONE(4, Shape.STONE, .105f, .58f, .38f, .34f, .40f, .018f, .73f),
    LUMEN(6, Shape.LUMEN, .057f, .52f, .10f, .78f, .075f, .065f, .55f);

    enum class Shape { EARTH, MOSS, STONE, LUMEN }

    /** Fixed start delay by chip index; Lumen releases paired, staggered groups. */
    fun birthAge(index: Int): Float {
        if (index !in 0 until particleCount) return MiningChipBurst.DURATION_TICKS.toFloat()
        return if (this == LUMEN) ((index and 1) * 1.45f) + (index / 2) * .22f
        else index * stagger
    }

    fun isActive(index: Int, age: Float): Boolean =
        index in 0 until particleCount && age.isFinite() && age >= birthAge(index) &&
            age >= 0f && age < MiningChipBurst.DURATION_TICKS

    /** Cell-relative horizontal offset, in tile units. */
    fun offsetX(index: Int, random: Float, time: Float): Float {
        if (index !in 0 until particleCount) return 0f
        val t = unitTime(time)
        val direction = if (index and 1 == 0) -1f else 1f
        val wave = wave(t, index) * flutter
        return (unitRandom(random) - .5f) * .20f + direction * t * drift + wave
    }

    /** Cell-relative vertical offset, in tile units; positive values travel down. */
    fun offsetY(index: Int, random: Float, time: Float): Float {
        if (index !in 0 until particleCount) return 0f
        val t = unitTime(time)
        val wave = wave(t, index + 3) * flutter * .45f
        return (unitRandom(random) - .5f) * .10f - lift * t + gravity * t * t + wave
    }

    /** Positive bounded half-width in tile units, gently shrinking over the burst. */
    fun width(index: Int, random: Float, time: Float): Float {
        if (index !in 0 until particleCount) return 0f
        return halfWidth * (.8f + unitRandom(random) * .4f) * (1f - .18f * unitTime(time))
    }

    private fun wave(time: Float, index: Int): Float =
        sin((time * 2.0 * PI + index * 1.37).toDouble()).toFloat()

    private fun unitRandom(value: Float): Float =
        if (value.isFinite()) value.coerceIn(0f, 1f) else .5f

    private fun unitTime(value: Float): Float =
        if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
}

object MiningChipEffect {
    /** The four receiptable mining materials only; unsupported tiles have no effect profile. */
    fun profile(material: Tile): MiningChipProfile? = when (material) {
        Tile.EARTH -> MiningChipProfile.EARTH
        Tile.MOSS -> MiningChipProfile.MOSS
        Tile.STONE -> MiningChipProfile.STONE
        Tile.LUMEN -> MiningChipProfile.LUMEN
        else -> null
    }
}
