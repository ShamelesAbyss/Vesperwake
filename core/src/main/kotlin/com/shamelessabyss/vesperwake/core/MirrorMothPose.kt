package com.shamelessabyss.vesperwake.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Stateless presentation policy for the existing Mirror Moth actor. Every method
 * is a scalar query so Canvas/EIDOLITH renderers can share it without allocating
 * one pose object per actor per frame. Phase is normalized to [0, 1].
 */
object MirrorMothPose {
    private fun normalizedPhase(value: Float): Double =
        if (value.isFinite()) value.coerceIn(0f, 1f).toDouble() else 0.0

    private fun angle(value: Float): Double = normalizedPhase(value) * (2.0 * PI)

    /** Independent folds keep paired wings from reading as a single flat flap. */
    fun wingSpread(phase: Float, resting: Boolean, rightWing: Boolean): Float {
        if (resting) return .47f
        val t=normalizedPhase(phase)
        val base=.32 + .68 * abs(2.0*t - 1.0)
        val direction=if(rightWing) 1.0 else -1.0
        val stagger=sin(t * (2.0 * PI)) * .09 * direction
        return (base + stagger).coerceIn(.23, 1.0).toFloat()
    }

    /** Small flight bank; the rain-sheltered/resting pose stays level and still. */
    fun bodyTiltDegrees(phase: Float, resting: Boolean): Float =
        if(resting) -18f else (sin(angle(phase)) * 4.5).toFloat()

    /** Opposing local wing folds make left and right silhouettes visibly stagger. */
    fun wingFoldDegrees(phase: Float, resting: Boolean, rightWing: Boolean): Float {
        if(resting) return 0f
        val direction=if(rightWing) -1.0 else 1.0
        return (sin(angle(phase)) * 7.0 * direction).toFloat()
    }

    /** A restrained vein-glint range; callers apply it only to decorative strokes. */
    fun veinAlpha(phase: Float, resting: Boolean): Int {
        if(resting) return 72
        val pulse=.5 + .5 * cos(angle(phase))
        return (72.0 + pulse * 78.0).toInt().coerceIn(72, 150)
    }
}
