// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** UI-thread observer of completed game redraws. Not panel, GPU, or whole-game FPS. */
internal class EidolithPlayablePacing {
    enum class Backend { NATIVE_TERRAIN_PRESENT, CANVAS_TERRAIN_ONLY, UNKNOWN }
    private val hist = Array(Backend.entries.size) { LongArray(251) }
    private val counts = LongArray(Backend.entries.size)
    private val observed = LongArray(Backend.entries.size)
    private val longest = LongArray(Backend.entries.size)
    private val overflow = LongArray(Backend.entries.size)
    private val max = LongArray(Backend.entries.size)
    private var first = -1L
    private var prev = -1L
    private var prevBackend = Backend.UNKNOWN
    private var segment = 0L
    private var total = 0L
    private var intervals = 0L
    private var interruptions = 0
    private var transitions = 0
    private var displayChanges = 0
    private var gaps = 0
    private var capped = false
    private var w = 0
    private var h = 0
    private var refresh: Int? = null
    private var firstThermal: Int? = null
    private var peakThermal: Int? = null
    private var lastThermal: Int? = null
    private var thermals = 0

    fun conditions(thermal: Int?, milliHz: Int?, width: Int, height: Int) {
        if (capped) return
        if (thermal != null && thermal in 0..6) {
            if (firstThermal == null) firstThermal = thermal
            peakThermal = maxOf(peakThermal ?: thermal, thermal)
            lastThermal = thermal
            if (thermals < Int.MAX_VALUE) thermals++
        }
        if (width <= 0 || height <= 0) return
        val rate = milliHz?.takeIf { it in 10_000..500_000 }
        if (w != 0 && (w != width || h != height || refresh != rate)) {
            if (displayChanges < Int.MAX_VALUE) displayChanges++
            breakRun()
        }
        w = width; h = height; refresh = rate
    }

    fun interrupt() {
        if (!capped && first >= 0L) {
            if (interruptions < Int.MAX_VALUE) interruptions++
            breakRun()
        }
    }

    private fun breakRun() { first = -1L; prev = -1L; segment = 0L; prevBackend = Backend.UNKNOWN }

    fun completedDraw(now: Long, backend: Backend) {
        if (capped || now < 0L) return
        if (backend == Backend.UNKNOWN) { interrupt(); return }
        if (first < 0 || now <= prev || backend != prevBackend || now - prev > 1_000_000_000L) {
            if (first >= 0L) {
                if (now > prev && now - prev > 1_000_000_000L && gaps < Int.MAX_VALUE) gaps++
                if (backend != prevBackend && transitions < Int.MAX_VALUE) transitions++
            }
            first = now; prev = now; segment = 0L; prevBackend = backend
            return
        }
        val dt = now - prev
        val warm = prev - first >= 5_000_000_000L
        prev = now
        if (!warm) return
        val i = backend.ordinal
        counts[i]++; intervals++
        observed[i] += dt; total += dt; segment += dt
        longest[i] = maxOf(longest[i],segment)
        max[i] = maxOf(max[i],dt)
        val bin = ((dt+999_999L)/1_000_000L).toInt()
        if (bin >= hist[i].size) overflow[i]++ else hist[i][bin]++
        capped = total >= 900_000_000_000L || intervals >= 216_000L
    }

    data class Bucket(val intervals: Long, val observedMs: Long, val longestMs: Long,
                      val p50CeilingMs: Int?, val p95CeilingMs: Int?, val p99CeilingMs: Int?,
                      val maxNs: Long?, val over250ms: Long)
    data class Snapshot(val native: Bucket, val canvas: Bucket, val backendTransitions: Int,
                        val interruptions: Int, val displayChanges: Int, val gapsOver1s: Int,
                        val width: Int?, val height: Int?, val refreshMilliHz: Int?,
                        val firstThermal: Int?, val lastThermal: Int?, val peakThermal: Int?,
                        val thermalSamples: Int, val sampleCapReached: Boolean)
    private fun bucket(backend: Backend): Bucket {
        val i = backend.ordinal
        fun q(p: Int): Int? {
            if (counts[i] == 0L) return null
            val target = (counts[i]*p+99L)/100L
            var n = 0L
            for (b in hist[i].indices) { n += hist[i][b]; if (n >= target) return b }
            return null // Tail is past the supported bins, not a clipped number.
        }
        return Bucket(counts[i],observed[i]/1_000_000L,longest[i]/1_000_000L,q(50),q(95),q(99),
            max[i].takeIf { counts[i] > 0 },overflow[i])
    }
    fun snapshot() = Snapshot(bucket(Backend.NATIVE_TERRAIN_PRESENT),bucket(Backend.CANVAS_TERRAIN_ONLY),
        transitions,interruptions,displayChanges,gaps,w.takeIf { it>0 },h.takeIf { it>0 },refresh,
        firstThermal,lastThermal,peakThermal,thermals,capped)
}
