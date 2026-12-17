package com.shamelessabyss.vesperwake.core

import kotlin.math.hypot

/** Immutable per-voice weights, multiplied by the existing SFX/fader/focus gain. */
data class StereoGains(val left: Float, val right: Float) {
    fun leftAt(gain: Float): Float = channelGain(left, gain)
    fun rightAt(gain: Float): Float = channelGain(right, gain)

    private fun channelGain(weight: Float, gain: Float): Float =
        if (weight.isFinite() && gain.isFinite()) weight.coerceIn(0f, 1f) * gain.coerceIn(0f, 1f) else 0f

    companion object {
        val UNITY = StereoGains(1f, 1f)
        val SILENT = StereoGains(0f, 0f)
    }
}

/** Confirmed one-shot cues only: offsets are source minus listener, in world tiles. */
object PositionalAudio {
    const val CUTOFF_TILES = 12.0
    const val FULL_PAN_TILES = 4.0

    /** Linear radial attenuation and balance panning; neither channel exceeds legacy unity. */
    fun gains(dx: Double, dy: Double): StereoGains {
        if (!dx.isFinite() || !dy.isFinite()) return StereoGains.SILENT
        val distance = hypot(dx, dy)
        if (distance >= CUTOFF_TILES) return StereoGains.SILENT
        if (distance == 0.0) return StereoGains.UNITY
        val attenuation = 1.0 - distance / CUTOFF_TILES
        val pan = (dx / FULL_PAN_TILES).coerceIn(-1.0, 1.0)
        return StereoGains(
            (attenuation * (1.0 - maxOf(0.0, pan))).toFloat(),
            (attenuation * (1.0 + minOf(0.0, pan))).toFloat(),
        )
    }
}
