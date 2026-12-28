// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** One continuous stationary jump on Tiny 142. Each observation is a
 * Vulkan submission and the Rust pose carried by that same frame. */
internal class ArcfallRun(
    private val attempt: Int,
    private val start: Long,
    private val origin: DrawnPrisma
) {
    val rows = StringBuilder()
    var settled = false
        private set
    private var lastTick = -1L
    private var lastTime = start
    private var height = 0.0
    private var rise = -1
    private var fall = -1
    private var land = -1

    init {
        check(origin.grounded && origin.heroSlot in 12..17)
        observe(start, origin)
    }

    fun observe(now: Long, p: DrawnPrisma) {
        if (p.tick == lastTick) return
        check(p.tick > lastTick && now >= lastTime && p.nativeSeed == 142L)
        check(abs(p.x - origin.x) < .02 && p.y.isFinite())
        lastTick = p.tick
        lastTime = now
        val slot = p.heroSlot
        rows.append("$attempt\t$now\t${p.tick}\t${p.nativeSeed}\t${p.x}\t${p.y}\t${p.grounded}\t$slot\n")
        if (!p.grounded) {
            height = maxOf(height, origin.y - p.y)
            if (slot in 84..86 && p.y < origin.y && rise < 0) rise = slot
            if (slot in 88..90 && rise >= 0 && fall < 0) fall = slot
        } else if (abs(p.y - origin.y) < .15) {
            if (slot in 91..93 && fall >= 0 && land < 0) land = slot
            if (slot in 12..17 && height > 1.0) settled = true
        }
    }

    fun receipt(): String? {
        if (!settled || land < 0) return null
        return "ARCFALL_DRAW_PASS seed=142 jump=$attempt rise=$rise fall=$fall land=$land " +
            "settled=1 start_ms=$start end_ms=$lastTime"
    }
}
