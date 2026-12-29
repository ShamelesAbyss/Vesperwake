// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Observe a walk off a dry lip. A vertical velocity near zero could also
 * mean a jump apex, so require a boot on the ground in the preceding tick.
 * Neither the step nor the two drawings can hold input or move the Hero. */
internal class Downstep {
    private var last = -1L
    private var x0 = 0.0
    private var y0 = 0.0
    private var planted = false
    private var left = false
    private var age = -1
    val frame: Int get() = when (age) {
        0, 1 -> 0
        in 2..5 -> 1
        else -> -1
    }

    fun clear() {
        last = -1L
        planted = false
        age = -1
    }

    fun observe(tick: Long, x: Double, y: Double, contact: Boolean, supported: Boolean, enabled: Boolean): Int {
        if (!enabled || tick < 0 || tick == Long.MAX_VALUE || !x.isFinite() || !y.isFinite()) {
            clear()
            return -1
        }
        if (tick == last && x == x0 && y == y0) return frame
        val dx = x - x0
        val dy = y - y0
        val moving = abs(dx) > 1e-9
        age = when {
            last < 0 || tick != last + 1 || contact || supported ||
                abs(dx) > .12 || dy <= 0.0 || dy >= .12 -> -1
            planted && moving && dy < .04 -> {
                left = dx < 0
                0
            }
            age !in 0..4 || (moving && left != (dx < 0)) -> -1
            else -> age + 1
        }
        last = tick
        x0 = x
        y0 = y
        planted = contact && supported
        return frame
    }

    companion object {
        fun layer(base: TrailPose, kit: RootsPanel?, frame: Int, enabled: Boolean): TrailPose {
            if (!enabled || kit == null || kit.dead || kit.hooked || kit.riding || kit.crouched ||
                kit.guarding != 0 || kit.castWord != 0 || kit.castX != 0 || kit.castY != 0 ||
                kit.ford != null) return base
            return when {
                frame == 0 && base == TrailPose.AIR_APEX -> TrailPose.DOWNSTEP_0
                frame == 1 && base == TrailPose.AIR_TIP -> TrailPose.DOWNSTEP_1
                else -> base
            }
        }
    }
}
