// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.ceil

/** Bounded single-run evidence, not the multi-run cutover verdict. No data is sent or saved. */
internal class EidolithOwnerFieldReport private constructor(
    private val revision: String, private val apk: String, private val route: String,
    private val requested: Backend, private val geometry: Geometry
) {
    enum class Backend { CANVAS, VULKAN }
    enum class Geometry { COMPACT, EXPANDED, UNCLASSIFIED }
    enum class Stop { COMPLETED, INTERRUPTED, THERMAL, UNSUPPORTED }
    data class Display(val width: Int, val height: Int, val rotation: Int?, val hz: Int?) {
        init { require(width in 1..16384 && height in 1..16384)
            require(rotation == null || rotation in 0..3); require(hz == null || hz in 1..480) }
        fun json() = """{"width_px":$width,"height_px":$height,"rotation":$rotation,"nominal_hz":$hz}"""
    }

    companion object {
        const val SAMPLE_CAP = 12000
        private val pin = Regex("[a-f0-9]{64}")
        private val commit = Regex("[a-f0-9]{40}")
        fun create(debug: Boolean, field: Boolean, packageName: String, isolatedOwnerTrial: Boolean,
                   ownerOptIn: Boolean, revision: String, apk: String, route: String,
                   requested: Backend, geometry: Geometry): EidolithOwnerFieldReport? {
            if (!EidolithOwnerFieldStorage.permitted(debug, field, packageName) ||
                !isolatedOwnerTrial || !ownerOptIn || !commit.matches(revision) ||
                !pin.matches(apk) || !pin.matches(route)) return null
            return EidolithOwnerFieldReport(revision, apk, route, requested, geometry)
        }
    }

    private val durations = LongArray(SAMPLE_CAP)
    private var size = 0
    private var overflow = 0L
    private var lost = 0L
    private var deadlines = 0
    private var misses = 0
    private var canvas = 0L
    private var exactVulkan = 0L
    private var mixed = 0L
    private var unknown = 0L
    private var closed = false

    /** Native Window duration callback, not a timestamp for pixel presentation. */
    @Synchronized fun windowFrame(totalNs: Long, deadlineNs: Long, callbackDrops: Int) {
        if (closed) return
        if (callbackDrops > 0) lost = plus(lost, callbackDrops.toLong())
        if (totalNs !in 1..300_000_000_000L) return
        if (size == SAMPLE_CAP) { overflow = plus(overflow, 1); return }
        durations[size++] = totalNs
        if (deadlineNs in 1..300_000_000_000L) {
            deadlines++
            // Android counts a hit only when TOTAL_DURATION is strictly less than DEADLINE.
            if (totalNs >= deadlineNs) misses++
        }
    }

    /**
     * Call once after composition with exact CURRENT visible drawable terrain coverage.
     * Resident content can be reused after exact identity validation. Hidden/prefetch
     * chunks do not count; a bitmap lookup/hit by itself does not count. No raw digests
     * or input details enter the report. This is Field draw authority, not a window token.
     */
    @Synchronized fun fieldDraw(visibleRequired: Int, exactGpuVisible: Int, canvasVisible: Int) {
        if (closed) return
        if (visibleRequired <= 0 || exactGpuVisible < 0 || canvasVisible < 0 ||
            exactGpuVisible.toLong() + canvasVisible != visibleRequired.toLong()) unknown = plus(unknown, 1)
        else if (exactGpuVisible == visibleRequired) exactVulkan = plus(exactVulkan, 1)
        else if (canvasVisible == visibleRequired) canvas = plus(canvas, 1)
        else mixed = plus(mixed, 1)
    }

    @Synchronized fun finish(
        outcome: Stop, listenerAvailable: Boolean, warmupMs: Int, elapsedMs: Int, start: Display?, end: Display?
    ): String {
        check(!closed)
        require(warmupMs in 0..900000 && elapsedMs in 0..120000)
        closed = true
        val sorted = durations.copyOf(size).apply { sort() }
        fun percentile(p: Double) = sorted[ceil(p * size).toInt() - 1]
        val metrics = if (size == 0) """{"samples":0,"status":"unmeasured"}""" else
            """{"samples":$size,"p50":${percentile(.50)},"p95":${percentile(.95)},"p99":${percentile(.99)},"max":${sorted.last()}}"""
        val authority = when {
            canvas > 0 && exactVulkan == 0L && mixed == 0L && unknown == 0L -> "canvas"
            exactVulkan > 0 && canvas == 0L && mixed == 0L && unknown == 0L -> "vulkan-exact-visible"
            canvas > 0 || exactVulkan > 0 || mixed > 0 -> "mixed-or-incomplete"
            else -> "unmeasured"
        }
        return """{"schema":"vesperwake-eidolith-owner-field-run-v1","app_package":"${EidolithOwnerFieldStorage.PACKAGE}","fixture":"seed8-isolated-field-v1","build_revision":"$revision","apk_sha256":"$apk","route_sha256":"$route","requested":"${requested.name}","geometry":"${geometry.name}","outcome":"${outcome.name}","warmup_ms":$warmupMs,"elapsed_ms":$elapsedMs,"display_before":${start?.json()},"display_after":${end?.json()},"authority":"$authority","authority_scope":"observed terrain draw calls only; not paired to Window samples","draws":{"canvas":$canvas,"vulkan_exact_visible":$exactVulkan,"mixed":$mixed,"unknown":$unknown},"hwui":{"scope":"Actual Field Window FrameMetrics; not panel presentation","listener_available":$listenerAvailable,"total_ns":$metrics,"deadline_observations":$deadlines,"deadline_misses":${if (deadlines == 0) null else misses},"dropped_callbacks":$lost,"overflow":$overflow},"panel_presentation_measured":false,"cutover_qualified":false}"""
    }

    /** Counters remain safely representable as JSON integers and cannot wrap. */
    private fun plus(value: Long, amount: Long) = minOf(value + amount, 1_000_000_000L)
}
