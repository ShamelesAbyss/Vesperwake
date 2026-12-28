// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Follow a resolved one-tile rise on the world worker. No stick sampling,
 * replay, collision query or delay before another action can take over. */
internal class HeroHighstep {
    private var last = -1L
    private var x0 = 0.0
    private var y0 = 0.0
    var frame = -1
        private set
    var left = false
        private set

    fun clear() {
        last = -1L
        frame = -1
        left = false
    }

    fun observe(tick: Long, x: Double, y: Double, grounded: Boolean, enabled: Boolean): Int {
        if (!enabled || !grounded || tick < 0 || tick == Long.MAX_VALUE || !x.isFinite() || !y.isFinite()) {
            clear()
            return -1
        }
        if (tick == last && x == x0 && y == y0) return frame
        val dx = x - x0
        val rise = y0 - y
        val moving = abs(dx) > 1e-9
        frame = when {
            last < 0 || tick - last != 1L || abs(dx) > .12 -> -1
            moving && rise in .95..1.01 -> {
                left = dx < 0
                0
            }
            frame !in 0..6 || abs(rise) > 1e-6 || (moving && left != (dx < 0)) -> -1
            else -> frame + 1
        }
        last = tick
        x0 = x
        y0 = y
        return frame
    }
}
