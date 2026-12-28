// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** A single Guard contact after the live bow shot. A parry can replace
 * several poses, so allow skipped frames but never stitch separate taps. */
internal class GuardRun(private val start: DrawnPrisma) {
    companion object {
        fun standing(p: DrawnPrisma) = p.nativeSeed == 142L && p.grounded &&
            p.weaponDrawn && p.mineMode && p.heroSlot in 12..17
    }

    init { check(standing(start)) }
    private var last = start.tick
    private var first = -1
    private var next = -1
    private var idle = false
    val trace = StringBuilder()
    val finished get() = idle || last - start.tick >= 64

    fun observe(p: DrawnPrisma) {
        if (finished || p.tick == last) return
        check(p.tick > last && p.nativeSeed == start.nativeSeed && p.grounded && p.weaponDrawn &&
            p.mineMode && abs(p.x - start.x) < .02 && abs(p.y - start.y) < .02)
        last = p.tick
        trace.append(" ${p.tick}=${p.heroSlot}")
        if (p.heroSlot in 94..96) {
            if (first < 0) first = p.heroSlot
            else if (p.heroSlot > first && next < 0) next = p.heroSlot
        } else if (first >= 0 && standing(p)) idle = true
    }

    fun receipt(): String? = if (idle && next > first)
        "BUCKLER_DRAW_PASS seed=142 first=$first next=$next idle=1" else null
}
