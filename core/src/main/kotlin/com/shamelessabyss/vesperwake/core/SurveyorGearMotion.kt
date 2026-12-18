package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

/**
 * Small presentation transform for equipment held in the Surveyor's hand.
 * Inputs are renderer-interpolated simulation poses; this policy owns no clock,
 * state, random source, inventory, or save data and allocates no per-frame object.
 */
object SurveyorGearMotion {
    /** Vertical offset in actor-local tile units. Invalid, idle, mining or reduced-motion input stays still. */
    fun verticalOffset(stride: Float, tuck: Float, moving: Boolean, mining: Boolean, animate: Boolean): Float {
        if (!animate || mining || !stride.isFinite() || !tuck.isFinite()) return 0f
        val gait = if (moving) stride.coerceIn(-1f, 1f) else 0f
        val jump = tuck.coerceIn(0f, 1f)
        return -.028f * abs(gait) - .045f * jump
    }

    /** Hand-anchored rotation in degrees; left/right gait mirrors naturally with the actor canvas. */
    fun rotationDegrees(stride: Float, tuck: Float, moving: Boolean, mining: Boolean, animate: Boolean): Float {
        if (!animate || mining || !stride.isFinite() || !tuck.isFinite()) return 0f
        val gait = if (moving) stride.coerceIn(-1f, 1f) else 0f
        val jump = tuck.coerceIn(0f, 1f)
        return (8f * gait + 5f * jump).coerceIn(-8f, 13f)
    }
}
