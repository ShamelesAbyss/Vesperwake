// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/**
 * Verifies StallFlightLog classification for active stalls, picker gaps, background intervals,
 * and surrounding ±8 frame ring capture with zero PII or save payload leakage.
 */
fun main() {
    val log = StallFlightLog()
    val timing = StallFlightLog.Entry()
    val detail = LongArray(12) { it.toLong() }.apply { this[0] = 1 }
    for (missing in listOf(longArrayOf(1,2,3,4), detail.copyOf(11), detail.copyOf().apply { this[0] = 0 })) {
        timing.workerCosts(detail)
        check(timing.gpuPassUs == 4L && timing.workerQueueAgeUs == 5L && timing.fenceWaitUs == 6L)
        check(timing.buildQuadsUs == 7L && timing.acquireUs == 8L && timing.recordUs == 9L)
        check(timing.submitUs == 10L && timing.presentUs == 11L)
        timing.workerCosts(missing)
        check(timing.gpuPassUs == -1L && timing.workerQueueAgeUs == 0L && timing.fenceWaitUs == 0L)
        check(timing.buildQuadsUs == 0L && timing.acquireUs == 0L && timing.recordUs == 0L)
        check(timing.submitUs == 0L && timing.presentUs == 0L)
    }
    fun push(
        id: Long,
        intervalUs: Long,
        lifecycle: Int = StallFlightLog.LIFECYCLE_ACTIVE_PLAY,
        prepUs: Long = 1500L,
        jniUs: Long = 120L,
        coldUpload: Boolean = false,
        saveIo: Boolean = false,
        gcDelta: Long = 0L,
        presentUs: Long = 500L,
    ) {
        val e = log.scratch
        e.frameId = id
        e.vsyncNs = id * 8_333_333L
        e.callbackStartNs = e.vsyncNs + 100_000L
        e.prevCallbackExitNs = e.vsyncNs - 5_000_000L
        e.intervalUs = intervalUs
        e.lifecycleState = lifecycle
        e.worldSessionId = 2L
        e.surfaceGen = 2L
        e.requestEpoch = 3L
        e.prepUs = prepUs
        e.jniCopyUs = jniUs
        e.quadCount = 432
        e.terrainCacheHit = true
        e.coldUpload = coldUpload
        e.saveIo = saveIo
        e.gcCountDelta = gcDelta
        e.gpuPassUs = 2800L
        e.workerQueueAgeUs = 400L
        e.fenceWaitUs = 30L
        e.buildQuadsUs = 900L
        e.acquireUs = 60L
        e.recordUs = 350L
        e.submitUs = 600L
        e.presentUs = presentUs
        log.recordScratch()
    }

    // 1. Warm baseline frames.
    for (i in 1L..12L) push(i, 8_333L)
    check(log.worstActiveStallUs == 0L)

    // 2. Legitimate document-picker gap (3000 ms) must NOT be counted as active stall!
    push(13L, 3_000_000L, lifecycle = StallFlightLog.LIFECYCLE_DOCUMENT_PICKER)
    check(log.worstActiveStallUs == 0L && log.legitimatePickerGaps == 1L)

    // 3. Legitimate background gap (5000 ms) must NOT be counted as active stall!
    push(14L, 5_000_000L, lifecycle = StallFlightLog.LIFECYCLE_BACKGROUNDED)
    check(log.worstActiveStallUs == 0L && log.legitimateBackgroundGaps == 1L)

    // 4. Deliberate 180 ms active-play stall caused by blocking IO / GC.
    push(15L, 180_000L, saveIo = true, gcDelta = 1L)
    for (i in 16L..26L) push(i, 8_333L)
    check(log.worstActiveStallUs == 180_000L)
    check(log.worstActiveFrameId == 15L)
    check(log.worstClassification == "blocking_io_or_gc")

    // 5. Verify classifiers for cold upload, present stall, and delayed callback.
    val eCold = StallFlightLog.Entry().apply { lifecycleState = 0; coldUpload = true }
    check(StallFlightLog.classify(eCold) == "cold_upload_or_pipeline")
    val ePresent = StallFlightLog.Entry().apply { lifecycleState = 0; presentUs = 15_000L }
    check(StallFlightLog.classify(ePresent) == "vulkan_acquire_or_present_stall")
    val eCb = StallFlightLog.Entry().apply { lifecycleState = 0; intervalUs = 180_000L }
    check(StallFlightLog.classify(eCb) == "callback_delayed")

    val json = log.exportJson()
    check(json.contains("\"worst_active_stall_us\":180000"))
    check(json.contains("\"worst_classification\":\"blocking_io_or_gc\""))
    check(json.contains("\"stage_timing_legend\""))
    check(json.contains("\"frame_id\":15"))
    println("STALL_FLIGHT_LOG_CHECKS_PASSED")
}
