// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/** Gate the first audible sample on measured post-start positions. */
object CinematicStart {
    const val WAIT = -1
    const val OPEN = -2
    const val STOP = -3

    fun next(picture: Int, audio: Int, corrections: Int, seekMs: Long): Int {
        if (picture < 0) return WAIT
        if (kotlin.math.abs(picture.toLong() - audio) <= 180) return OPEN
        if (corrections >= 3) return STOP
        // An asynchronous seek also consumes picture time. Compensate only
        // for measured lag, never for an audio stream already ahead.
        return picture + if (audio < picture) seekMs.coerceIn(0, 180).toInt() else 0
    }
}
