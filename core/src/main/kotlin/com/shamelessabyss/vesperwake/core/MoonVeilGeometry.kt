package com.shamelessabyss.vesperwake.core

import kotlin.math.sin

/** Normalized coordinates, evaluated only when the Canvas cache is rebuilt. */
object MoonVeilGeometry {
    const val BANDS = 3
    const val STEPS = 48

    fun opacity(daylight: Float): Int {
        if (!daylight.isFinite()) return 0
        val night = ((.46f - daylight) / .46f).coerceIn(0f, 1f)
        return (32f * night * night + .5f).toInt()
    }

    fun x(band: Int, t: Float): Float = .04f + .025f * band + (.59f - .045f * band) * t

    fun y(fen: Boolean, band: Int, t: Float, hem: Boolean): Float {
        val phase = if (fen) .28f else .79f
        val curl = sin((t * 7.3f + phase).toDouble()).toFloat()
        val detail = sin((t * 17.6f + phase * 2f).toDouble()).toFloat()
        val fold = .185f - .10f * t + .047f * curl + .007f * detail
        val taper = 4f * t * (1f - t)
        val width = taper * (.011f + .006f * (.5f + .5f * detail)) * (1f - band * .18f)
        return fold + band * .032f + if (hem) width else 0f
    }
}
