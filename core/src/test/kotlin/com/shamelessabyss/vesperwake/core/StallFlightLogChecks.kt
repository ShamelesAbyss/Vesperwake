// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/**
 * Verifies StallFlightLog classification for active stalls, picker gaps, background intervals,
 * and surrounding ±8 frame ring capture with zero PII or save payload leakage.
 */
fun main() {
    checkPlayIntervals()
    checkDisplayWindows()
    checkLongView()
    checkCrossings()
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

// Keep transition gaps in the main recorder only. A genuine 1.3 s stall
// between playable frames must be visible even after the rolling window wraps.
private fun checkLongView() {
    val trace=PlayIntervals()
    val proof=longArrayOf(1,3,4,1)
    var now=0L
    var frame=0L
    fun tick(gap:Long,hz:Int=120,thermal:Int=-1,repeated:Boolean=false,sid:Long=7) {
        now+=gap
        if(!repeated)proof[3]++
        trace.record(now,sid,proof,++frame,0,0,hz=hz,width=880,height=1000,thermal=thermal)
    }
    tick(1)
    tick(50_000_000L,thermal=1)
    tick(50_000_001L,thermal=3,repeated=true)
    tick(1_011_000_000L,thermal=12)
    repeat(72_000){ tick(8_333_333L,thermal=0) }
    val a=trace.display
    check(a.intervals==72_003L && a.longGaps==2L && a.unchanged==1L)
    check(a.peakSeverity==3 && a.longestNs==1_011_000_000L && a.recent.percentileMs(99)==8)
    trace.interrupt()
    tick(3_000_000_000L,thermal=6)
    check(a.intervals==72_003L && a.peakSeverity==3)
    tick(850_000_000L,60,6)
    tick(16_666_667L,60)
    tick(16_666_667L,60)
    check(trace.previousDisplay===a && trace.display.intervals==2L)
    check(trace.display.longGaps==0L && trace.display.peakSeverity == -1)
    tick(600_000_000L,60,6,sid=18)
    check(trace.display.intervals==0L && trace.previousDisplay.intervals==0L)
    check(trace.previousDisplay.peakSeverity == -1 && trace.display.longestNs==0L)
}

private fun checkDisplayWindows() {
    val trace=PlayIntervals()
    val proof=longArrayOf(1,3,4,1)
    var now=0L
    var frame=0L
    fun tick(ms:Long,width:Int=880,hz:Int=120,sid:Long=7) {
        now+=ms*1_000_000L
        proof[3]++
        trace.record(now,sid,proof,++frame,0,0,hz=hz,width=width,height=1000)
    }
    tick(8)
    repeat(275){tick(8)}
    check(trace.display.recent.samples==240)
    tick(900,1000)
    tick(810,1050)
    tick(94,1600,60)
    check(trace.display.recent.samples==0)
    repeat(70){tick(16,1600,60)}
    check(trace.display.matches(1600,1000,60) && trace.display.recent.percentileMs(95)==16)
    check(trace.previousDisplay.matches(880,1000,120) && trace.previousDisplay.recent.percentileMs(99)==8)
    tick(910,1600,120)
    tick(8,1600,120)
    check(trace.display.recent.samples==1 && trace.previousDisplay.recent.samples==70)
    trace.interrupt()
    tick(850,1600,120)
    proof[2]++
    tick(800,1600,120)
    check(trace.display.recent.samples==1)
    tick(8,1600,120,8)
    check(trace.display.recent.samples==0 && !trace.previousDisplay.valid)
    check(trace.stalls>=3) // Preserve the original full trace.
}

private fun checkPlayIntervals() {
    val trace = PlayIntervals()
    val proof = longArrayOf(1,3,4,6)
    var now = 1_000_000L
    var id = 0L
    fun next(ms:Long, sid:Long=9L) {
        now += ms*1_000_000L
        id++
        trace.record(now,sid,proof,id,id*11,id*13)
    }
    next(2800)
    next(16)
    check(trace.pairs==1L && trace.repeatedPresent==1L)
    check(trace.activeNanos==16_000_000L)
    trace.interrupt()
    next(3200)
    proof[1]++
    next(3100)
    proof[2]++
    next(3000)
    proof[3]=1
    next(3700)
    next(4400,11)
    next(4400)
    check(trace.activeNanos==16_000_000L)
    proof[0]=0
    next(4400)
    proof[0]=1
    next(4400)
    id++
    next(3800)
    check(trace.pairs==1L && trace.stalls==0L)
    val previous=id
    next(1300)
    check(trace.worstUs==1_300_000L && trace.stalls==1L)
    check(trace.worstPreviousFrame==previous && trace.worstPreviousPrepUs==previous*11 &&
        trace.worstPreviousJniUs==previous*13)
    check(trace.recent.percentileMs(99)==250)
    repeat(512) { proof[3]++; next(8) }
    check(trace.pairs==514L && trace.repeatedPresent==2L && trace.stalls==1L)
    check(trace.recent.samples==240 && trace.recent.percentileMs(99)==8 && trace.worstUs==1_300_000L)
    next(50)
    next(51)
    check(trace.stalls==2L)
    println("Active gameplay intervals retain 1.3s stall, reject 9 transitions and wrap at 240 samples")
}

private fun checkCrossings() {
    val trace=PlayIntervals()
    val proof=longArrayOf(1,3,4,6)
    var now=0L
    var id=0L
    fun sample(region:Int,ms:Long=8,depth:Int=0,rain:Int=0,hz:Int=120,sid:Long=7) {
        now+=ms*1_000_000
        id++
        trace.record(now,sid,proof,id,id*3,id*5,region,depth,rain,id*7,hz)
    }
    sample(1)
    sample(6,16)
    check(trace.biome.pairs==1L && trace.biome.missedPeriods==1L && trace.biome.overBudget==1L)
    check(trace.biome.from==1 && trace.biome.to==6)
    sample(1,60)
    check(trace.biome.crossings==2L && trace.biome.gaps==1L && trace.biome.samePresent==2L)
    check(trace.biome.worstPreviousBuilderUs==14L && trace.biome.worstPreviousPrepUs==6L &&
        trace.biome.worstPreviousJniUs==10L)
    proof[3]++
    sample(1,16,1,1)
    check(trace.depth.crossings==1L && trace.rain.crossings==1L && trace.biome.pairs==3L)
    repeat(50) { sample(1,8,1,1) }
    check(trace.biome.pairs==51L && trace.depth.pairs==51L && trace.rain.pairs==51L && trace.steady.pairs==0L)
    sample(1,8,1,1)
    check(trace.steady.pairs==1L && trace.depth.pairs==51L)
    trace.interrupt()
    sample(3,500)
    sample(1,500,hz=60)
    proof[2]++
    sample(2,500)
    proof[1]++
    sample(3,500)
    sample(4,500,sid=2L)
    sample(5,500)
    id++
    sample(6,500)
    proof[0]=0
    sample(3,500)
    proof[0]=1
    sample(2,500)
    check(trace.biome.crossings==2L && trace.rain.crossings==1L)
    repeat(300){ sample(2+((it+1)%2),8) }
    check(trace.biome.crossings==302L && trace.biome.intervals.count==240)
    check(trace.biome.intervals.sortedUs().all { it==8000L })
    check(trace.biome.intervals.worstUs==60000L)
    check(trace.biome.builderCpu.sortedUs().last()==id*7)
    println("Scene crossings reject unrelated lifecycle, display, session and proof gaps, preserve overlaps and wrap cleanly")
}
