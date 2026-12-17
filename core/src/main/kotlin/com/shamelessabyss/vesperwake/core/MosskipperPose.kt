package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

/** Allocation-free, visual-only channels in tile units; driven by the existing slide phase. */
object MosskipperPose {
    fun phase(gait:Float):Float = if (gait.isFinite()) gait.coerceIn(-1f,1f) else 0f

    // The positive lobe releases one foot; the opposing foot holds its rest contact.
    // Squaring makes the swing enter and leave stance with a zero slope.
    fun swing(phase:Float):Float {
        val p = phase.coerceAtLeast(0f)
        return p*p
    }

    fun lift(swing:Float):Float = .061f*swing
    fun reach(swing:Float):Float = .046f*swing
    fun bob(phase:Float):Float = .013f*phase*phase

    // Canted leaf rotation around its root, not a stretch of the canonical body.
    fun leafDegrees(phase:Float):Float = 9f*phase*abs(phase)
}
