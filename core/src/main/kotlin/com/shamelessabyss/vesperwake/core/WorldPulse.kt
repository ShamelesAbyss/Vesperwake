// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * One pending wake per field on the shared world executor. [tick] returns
 * the existing fixed-step clock after publishing its immutable snapshot.
 * This scheduler neither advances the simulation nor reads a world itself.
 */
class WorldPulse(
    private val lane: ScheduledExecutorService,
    private val periodNs: Long,
    private val clock: () -> Long = System::nanoTime,
    private val tick: () -> Long
) {
    init { require(periodNs in 1_000_000L..1_000_000_000L) }
    private var generation = 0L
    private var task: ScheduledFuture<*>? = null
    @Volatile var wakes = 0L
        private set
    @Volatile var overruns = 0L
        private set

    @Synchronized fun start() {
        if (task != null) return
        val token = ++generation
        val work = object : Runnable {
            override fun run() {
                if (!current(token)) return
                // Never hold our monitor while a tick, disk operation or
                // native callback is running. Pause must not wait for them.
                val published = tick()
                val elapsed = if (published == 0L) 0L else clock() - published
                val delay = afterWork(periodNs, elapsed)
                synchronized(this@WorldPulse) {
                    if (generation != token) return
                    wakes++
                    if (elapsed >= periodNs) overruns++
                    task = lane.schedule(this, delay, TimeUnit.NANOSECONDS)
                }
            }
        }
        task = lane.schedule(work, 0L, TimeUnit.NANOSECONDS)
    }

    @Synchronized private fun current(token: Long) = token == generation

    @Synchronized fun stop() {
        ++generation
        task?.cancel(false)
        task = null
    }

    companion object {
        // Charge all work (including prefetch) to this simulation interval.
        // An overrun must not enqueue a burst of fixed-rate callbacks.
        internal fun afterWork(period: Long, elapsed: Long): Long =
            (period - elapsed.coerceIn(0L, period)).coerceAtLeast(500_000L)
    }
}
