// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/** Page 97 is optional. The world lane owns its timing and counters.
 * A platform notification can extend the veto from the UI thread without
 * blocking edits, visible terrain reads or a pending viewport change. */
class TerrainHeadroom {
    @Volatile private var memoryUntil = 0L
    @Volatile private var resizeUntil = 0L
    private var retryAt = 0L
    private var strikes = 0
    @Volatile var surveys = 0L
        private set
    @Volatile var overruns = 0L
        private set

    fun memoryPressure(nowMs: Long) {
        memoryUntil = maxOf(memoryUntil, nowMs + 30_000)
    }
    /** On a changing surface reserve six nominal callbacks for the visible
     * scene. A fresh size extends this independently of heap/thermal vetoes.
     * Called on the UI thread. Only speculative page 97 reads this deadline. */
    fun resized(nowMs: Long, displayHz: Int) {
        val rate = displayHz.coerceIn(60, 120)
        val grace = (6_000L + rate - 1) / rate
        resizeUntil = maxOf(resizeUntil, nowMs + grace)
    }

    fun maySurvey(nowMs: Long) =
        nowMs >= resizeUntil && nowMs >= memoryUntil && nowMs >= retryAt

    fun measured(nowMs: Long, totalNs: Long, displayHz: Int) {
        surveys++
        // Include the foreground step. Leave a quarter of one interval
        // for scheduling and delivery. No skips in world time or input.
        if (totalNs < 0L || totalNs > 750_000_000L / displayHz.coerceIn(60,240)) {
            overruns++
            strikes = minOf(5, strikes + 1)
            retryAt = nowMs + (50L shl (strikes - 1))
        } else {
            strikes = maxOf(0, strikes - 1)
        }
    }
}
