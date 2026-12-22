// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/**
 * Bounded, zero-allocation preallocated stall flight recorder (Section 04).
 *
 * Captures the single worst active-play stall plus surrounding ±8 frames in a 17-slot ring,
 * keeping zero PII and zero save payloads. Pure Kotlin so POSIX JVM tests can verify
 * classification of active stalls, document-picker gaps, and background intervals directly.
 */
class StallFlightLog {
    class Entry {
        var frameId: Long = 0L
        var vsyncNs: Long = 0L
        var callbackStartNs: Long = 0L
        var prevCallbackExitNs: Long = 0L
        var intervalUs: Long = 0L
        var lifecycleState: Int = 0
        var worldSessionId: Long = 0L
        var surfaceGen: Long = 0L
        var requestEpoch: Long = 0L
        var prepUs: Long = 0L
        var jniCopyUs: Long = 0L
        var quadCount: Int = 0
        var terrainCacheHit: Boolean = false
        var coldUpload: Boolean = false
        var saveIo: Boolean = false
        var gcCountDelta: Long = 0L
        var gpuPassUs: Long = -1L
        var workerQueueAgeUs: Long = 0L
        var fenceWaitUs: Long = 0L
        var buildQuadsUs: Long = 0L
        var acquireUs: Long = 0L
        var recordUs: Long = 0L
        var submitUs: Long = 0L
        var presentUs: Long = 0L

        fun workerCosts(proof: LongArray) {
            val current = proof.size == 12 && proof[0] == 1L
            gpuPassUs = if (current) proof[4] else -1L
            workerQueueAgeUs = if (current) proof[5] else 0L
            fenceWaitUs = if (current) proof[6] else 0L
            buildQuadsUs = if (current) proof[7] else 0L
            acquireUs = if (current) proof[8] else 0L
            recordUs = if (current) proof[9] else 0L
            submitUs = if (current) proof[10] else 0L
            presentUs = if (current) proof[11] else 0L
        }

        fun copyFrom(src: Entry) {
            frameId = src.frameId
            vsyncNs = src.vsyncNs
            callbackStartNs = src.callbackStartNs
            prevCallbackExitNs = src.prevCallbackExitNs
            intervalUs = src.intervalUs
            lifecycleState = src.lifecycleState
            worldSessionId = src.worldSessionId
            surfaceGen = src.surfaceGen
            requestEpoch = src.requestEpoch
            prepUs = src.prepUs
            jniCopyUs = src.jniCopyUs
            quadCount = src.quadCount
            terrainCacheHit = src.terrainCacheHit
            coldUpload = src.coldUpload
            saveIo = src.saveIo
            gcCountDelta = src.gcCountDelta
            gpuPassUs = src.gpuPassUs
            workerQueueAgeUs = src.workerQueueAgeUs
            fenceWaitUs = src.fenceWaitUs
            buildQuadsUs = src.buildQuadsUs
            acquireUs = src.acquireUs
            recordUs = src.recordUs
            submitUs = src.submitUs
            presentUs = src.presentUs
        }

        fun toJson(): String =
            "{\"frame_id\":$frameId,\"vsync_ns\":$vsyncNs,\"cb_start_ns\":$callbackStartNs," +
                "\"prev_cb_exit_ns\":$prevCallbackExitNs,\"interval_us\":$intervalUs," +
                "\"lifecycle_state\":$lifecycleState,\"world_sid\":$worldSessionId," +
                "\"surface_gen\":$surfaceGen,\"request_epoch\":$requestEpoch," +
                "\"prep_us\":$prepUs,\"jni_copy_us\":$jniCopyUs,\"quad_count\":$quadCount," +
                "\"terrain_cache_hit\":$terrainCacheHit,\"cold_upload\":$coldUpload," +
                "\"save_io\":$saveIo,\"gc_delta\":$gcCountDelta,\"gpu_pass_us\":$gpuPassUs," +
                "\"worker_queue_age_us\":$workerQueueAgeUs,\"fence_wait_us\":$fenceWaitUs," +
                "\"build_quads_us\":$buildQuadsUs,\"acquire_us\":$acquireUs," +
                "\"record_us\":$recordUs,\"submit_us\":$submitUs,\"present_us\":$presentUs}"
    }

    private val ring = Array(WINDOW_SIZE) { Entry() }
    private val worstWindow = Array(WINDOW_SIZE) { Entry() }
    private var ringCursor = 0
    private var totalRecorded = 0L
    private var pendingAfterStall = 0
    private var pendingStallSlot = 0
    var worstActiveStallUs: Long = 0L
        private set
    var worstActiveFrameId: Long = 0L
        private set
    var worstClassification: String = "none"
        private set
    var legitimatePickerGaps: Long = 0L
        private set
    var legitimateBackgroundGaps: Long = 0L
        private set
    private var capturedWindowCount = 0

    // Reusable scratch entry for zero-allocation caller fill.
    val scratch = Entry()

    @Synchronized
    fun recordScratch() {
        val dst = ring[ringCursor]
        dst.copyFrom(scratch)
        val idx = ringCursor
        ringCursor = (ringCursor + 1) % WINDOW_SIZE
        totalRecorded++

        val interval = dst.intervalUs
        if (interval > STALL_THRESHOLD_US) {
            when (dst.lifecycleState) {
                LIFECYCLE_DOCUMENT_PICKER -> {
                    legitimatePickerGaps++
                    return
                }
                LIFECYCLE_BACKGROUNDED, LIFECYCLE_PAUSED_MENU, LIFECYCLE_LOADING, LIFECYCLE_SURFACE_RECOVERY -> {
                    legitimateBackgroundGaps++
                    return
                }
            }
        }
        if (dst.lifecycleState == LIFECYCLE_ACTIVE_PLAY && interval > ACTIVE_FREEZE_THRESHOLD_US && interval > worstActiveStallUs) {
            worstActiveStallUs = interval
            worstActiveFrameId = dst.frameId
            worstClassification = classify(dst)
            pendingStallSlot = idx
            pendingAfterStall = HALF_WINDOW
            snapshotWindow()
        } else if (pendingAfterStall > 0) {
            pendingAfterStall--
            snapshotWindow()
        }
    }

    private fun snapshotWindow() {
        val available = totalRecorded.coerceAtMost(WINDOW_SIZE.toLong()).toInt()
        capturedWindowCount = available
        val start = if (totalRecorded < WINDOW_SIZE) 0 else ringCursor
        for (i in 0 until available) {
            worstWindow[i].copyFrom(ring[(start + i) % WINDOW_SIZE])
        }
    }

    @Synchronized
    fun exportJson(): String {
        val sb = StringBuilder(2048)
        sb.append("{\"window_size\":").append(WINDOW_SIZE)
            .append(",\"total_recorded\":").append(totalRecorded)
            .append(",\"worst_active_stall_us\":").append(worstActiveStallUs)
            .append(",\"worst_active_frame_id\":").append(worstActiveFrameId)
            .append(",\"worst_classification\":\"").append(worstClassification).append('"')
            .append(",\"legitimate_picker_gaps\":").append(legitimatePickerGaps)
            .append(",\"legitimate_background_gaps\":").append(legitimateBackgroundGaps)
            .append(",\"stage_timing_legend\":\"interval_us=vsync-to-vsync gap; prep_us=Kotlin scene/cache prep; jni_copy_us=JNI array copy; worker_queue_age_us=Vulkan mailbox latency; gpu_pass_us=hardware GPU timestamp duration (-1 if unavailable); gc_delta=ART GC count change\"")
            .append(",\"frames\":[")
        for (i in 0 until capturedWindowCount) {
            if (i > 0) sb.append(',')
            sb.append(worstWindow[i].toJson())
        }
        sb.append("]}")
        return sb.toString()
    }

    companion object {
        const val HALF_WINDOW = 8
        const val WINDOW_SIZE = HALF_WINDOW * 2 + 1 // 17 slots: 8 before + stall + 8 after
        const val STALL_THRESHOLD_US = 150_000L
        const val ACTIVE_FREEZE_THRESHOLD_US = 50_000L

        const val LIFECYCLE_ACTIVE_PLAY = 0
        const val LIFECYCLE_LOADING = 1
        const val LIFECYCLE_PAUSED_MENU = 2
        const val LIFECYCLE_BACKGROUNDED = 3
        const val LIFECYCLE_DOCUMENT_PICKER = 4
        const val LIFECYCLE_SURFACE_RECOVERY = 5

        fun classify(e: Entry): String = when {
            e.lifecycleState == LIFECYCLE_DOCUMENT_PICKER -> "legitimate_picker_gap"
            e.lifecycleState == LIFECYCLE_BACKGROUNDED -> "legitimate_background_gap"
            e.lifecycleState != LIFECYCLE_ACTIVE_PLAY -> "non_active_transition"
            e.saveIo || e.gcCountDelta > 0L -> "blocking_io_or_gc"
            e.coldUpload -> "cold_upload_or_pipeline"
            e.acquireUs + e.presentUs + e.fenceWaitUs >= 12_000L -> "vulkan_acquire_or_present_stall"
            e.workerQueueAgeUs >= 12_000L -> "worker_backpressure"
            e.jniCopyUs >= 8_000L -> "jni_copy_spike"
            e.prepUs >= 12_000L -> "kotlin_prep_spike"
            else -> "callback_delayed"
        }
    }
}
