package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Tile-local two-bone inverse kinematics for visual limbs. Roots and targets
 * are normalized; y increases toward the floor. No world state or clocks.
 */
class TwoBonePose(private val near: Float, private val far: Float) {
    init {
        require(near in .001f..2f && far in .001f..2f) { "Invalid normalized bone length" }
    }

    /**
     * Append two Canvas-compatible segments into caller-owned storage.
     * Reach clamps preserve fixed bone lengths, even for unreachable goals.
     */
    fun write(rootX: Float, rootY: Float, targetX: Float, targetY: Float, bendLeft: Boolean,
              out: FloatArray, offset: Int) {
        require(offset >= 0 && offset <= out.size - 8)
        require(rootX in -4f..4f && rootY in -4f..4f && targetX in -4f..4f && targetY in -4f..4f)
        val dx = targetX - rootX
        val dy = targetY - rootY
        val straight = sqrt(dx * dx + dy * dy)
        // The degenerate goal directly at the root uses a stable, downward direction.
        val ux = if (straight > .00001f) dx / straight else 0f
        val uy = if (straight > .00001f) dy / straight else 1f
        val reach = straight.coerceIn(abs(near - far) + .00001f, near + far - .00001f)
        val along = (near * near + reach * reach - far * far) / (2f * reach)
        val height = sqrt((near * near - along * along).coerceAtLeast(0f)) *
            if (bendLeft) 1f else -1f
        val jointX = rootX + ux * along - uy * height
        val jointY = rootY + uy * along + ux * height
        out[offset] = rootX
        out[offset + 1] = rootY
        out[offset + 2] = jointX
        out[offset + 3] = jointY
        out[offset + 4] = jointX
        out[offset + 5] = jointY
        out[offset + 6] = rootX + ux * reach
        out[offset + 7] = rootY + uy * reach
    }
}

/**
 * Four light-catching Glassback legs. Opposite pairs trade support and swing
 * using the existing measured scuttle signal; zero is the original resting pose.
 */
class GlassbackLimbPose {
    private val limb = TwoBonePose(.044f, .043f)

    /** Returns stroke alpha or zero when the original talons alone should be drawn. */
    fun write(scuttle: Float, segments: FloatArray): Int {
        require(segments.size >= 32)
        val gait = if (scuttle.isFinite()) scuttle.coerceIn(-1f, 1f) else 0f
        if (gait == 0f) return 0
        val travel = gait * .028f
        val liftA = gait.coerceAtLeast(0f) * .025f
        val liftB = (-gait).coerceAtLeast(0f) * .025f
        limb.write(-.244f, -.071f, -.270f + travel, -.017f - liftA, true, segments, 0)
        limb.write(.247f, -.071f, .274f - travel, -.017f - liftB, false, segments, 8)
        limb.write(-.075f, -.071f, -.091f - travel, -.017f - liftB, true, segments, 16)
        limb.write(.095f, -.071f, .111f + travel, -.017f - liftA, false, segments, 24)
        return (abs(gait) * 1275f + .5f).toInt().coerceAtMost(255)
    }
}
