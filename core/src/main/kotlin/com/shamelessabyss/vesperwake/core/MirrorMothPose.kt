package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

/** Projected wing opening, not a transform of the abdomen or world-space location. */
object MirrorMothPose {
    const val FOLDED = .47f
    const val MIN_SPREAD = .32f

    fun opening(phase:Float):Float {
        // Ease the existing triangle wave at both turning points and across the loop seam.
        val cycle = if (phase.isFinite()) phase.coerceIn(0f,1f) else 0f
        val edge = abs(2f*cycle-1f)
        return (edge*edge*(3f-2f*edge)).coerceIn(0f,1f)
    }

    fun spread(opening:Float,resting:Boolean):Float =
        if (resting) FOLDED else MIN_SPREAD+(1f-MIN_SPREAD)*opening

    /** Broadside retains the canonical colors; folded wings as seen on edge reflect less light. */
    fun reflection(opening:Float,resting:Boolean):Float = if (resting) 1f else opening*opening

    /** Opaque interpolation of two fixed art colors without intermediate objects. */
    fun reflectiveColor(edge:Int,broadside:Int,reflection:Float):Int {
        fun channel(shift:Int):Int {
            val a = (edge ushr shift) and 255
            val b = (broadside ushr shift) and 255
            return (a+(b-a)*reflection+.5f).toInt()
        }
        return (255 shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
}
