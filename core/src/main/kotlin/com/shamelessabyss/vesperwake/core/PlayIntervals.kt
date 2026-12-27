// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/**
 * Keep the original all-callback trace intact. This second measurement covers
 * consecutive playable callbacks on ONE proven surface, including long gaps.
 * A repeated present counter is not necessarily a dropped frame. Two callbacks
 * can sample the same Vulkan commit before the worker reaches the next one.
 */
class PlayIntervals {
    val recent = FrameWindow()
    // Diagnostics retain the complete trace. The in-game comparison uses
    // two separate windows and never crosses a resize or refresh change.
    var display = DisplayWindow()
        private set
    var previousDisplay = DisplayWindow()
        private set
    private fun selectDisplay(session:Long,w:Int,h:Int,hz:Int):Boolean {
        if(session!=lastSession) {
            display.clear()
            previousDisplay.clear()
        }
        if(display.matches(w,h,hz))return true
        // Ignore transient layouts while the surface is being resized.
        if(display.recent.samples>=2) {
            val reusable=previousDisplay
            previousDisplay=display
            display=reusable
        }
        display.clear(w,h,hz)
        return false
    }
    var pairs = 0L
        private set
    var repeatedPresent = 0L
        private set
    var stalls = 0L
        private set
    var worstUs = 0L
        private set
    var worstPreviousPrepUs = 0L
        private set
    var worstPreviousJniUs = 0L
        private set
    var worstPreviousFrame = 0L
        private set
    private var lastVsync = 0L
    private var lastSession = 0L
    private var lastEpoch = 0L
    private var lastGeneration = 0L
    private var lastPresent = 0L
    private var lastFrame = 0L
    private var lastPrep = 0L
    private var lastJni = 0L

    val biome = SceneIntervals()
    val depth = SceneIntervals()
    val rain = SceneIntervals()
    val steady = SceneIntervals()
    private var lastRegion = 0
    private var lastDepth = 0
    private var lastRain = 0
    private var lastBuilderUs = -1L
    private var lastHz = 0

    // Accumulate adjacent, proven gameplay frames only. No time accrues
    // while paused, in menus, or across a lost surface / session boundary.
    @Volatile var activeNanos=0L
        private set
    private fun forgetEdges() {
        biome.interrupt()
        depth.interrupt()
        rain.interrupt()
    }
    fun interrupt() {
        lastPresent = 0L
        forgetEdges()
    }

    fun record(vsyncNs:Long, session:Long, proof:LongArray, frame:Long, prepUs:Long, jniUs:Long,
               region:Int=0, below:Int=0, wet:Int=0, builderUs:Long=-1L, hz:Int=0, width:Int=0, height:Int=0, thermal:Int=-1) {
        if (proof.size < 4 || proof[0] != 1L || proof[2] == 0L || proof[3] <= 0L) {
            interrupt()
            return
        }
        val sameDisplay=selectDisplay(session,width,height,hz)
        if (lastPresent != 0L && lastSession == session && lastEpoch == proof[1] &&
            lastGeneration == proof[2] && lastPresent <= proof[3] &&
            frame == lastFrame+1 && vsyncNs > lastVsync) {
            val gap = vsyncNs-lastVsync
            if(gap in 1..1_000_000_000L) activeNanos+=gap
            val repeated = lastPresent == proof[3]
            if (region>0 && lastRegion>0 && hz==lastHz) {
                val change = biome.observe(vsyncNs,lastRegion,region)
                val dive = depth.observe(vsyncNs,lastDepth,below)
                val storm = rain.observe(vsyncNs,lastRain,wet)
                if (change) biome.record(gap,repeated,hz,builderUs,lastBuilderUs,lastPrep,lastJni)
                if (dive) depth.record(gap,repeated,hz,builderUs,lastBuilderUs,lastPrep,lastJni)
                if (storm) rain.record(gap,repeated,hz,builderUs,lastBuilderUs,lastPrep,lastJni)
                if (!change && !dive && !storm)
                    steady.record(gap,repeated,hz,builderUs,lastBuilderUs,lastPrep,lastJni)
            } else forgetEdges()
            if(sameDisplay && display.valid)display.observe(gap,repeated,thermal)
            recent.duration(gap)
            pairs++
            if (lastPresent == proof[3]) repeatedPresent++
            if (gap > StallFlightLog.ACTIVE_FREEZE_THRESHOLD_US*1000L) stalls++
            // An interval ends BEFORE the new callback's preparation starts.
            // Preserve the previous costs as context, not a causal diagnosis.
            if (gap/1000L > worstUs) {
                worstUs = gap/1000L
                worstPreviousFrame = lastFrame
                worstPreviousPrepUs = lastPrep
                worstPreviousJniUs = lastJni
            }
        } else forgetEdges()
        lastRegion = region
        lastDepth = below
        lastRain = wet
        lastBuilderUs = builderUs
        lastHz = hz
        lastVsync = vsyncNs
        lastSession = session
        lastEpoch = proof[1]
        lastGeneration = proof[2]
        lastPresent = proof[3]
        lastFrame = frame
        lastPrep = prepUs
        lastJni = jniUs
    }
}

/** One contiguous layout. No per-callback allocation, no device assumptions. */
class DisplayWindow {
    val recent=FrameWindow()
    var width=0; private set
    var height=0; private set
    var hz=0; private set
    val valid get()=width>0 && height>0 && hz>0
    fun matches(w:Int,h:Int,rate:Int)=width==w && height==h && hz==rate
    // Long play totals for this one geometry survive the 240-interval ring.
    // Keep only aggregates, with no frame object or unbounded event list.
    var intervals=0L; private set
    var unchanged=0L; private set
    var longGaps=0L; private set
    var longestNs=0L; private set
    var peakSeverity=-1; private set
    internal fun observe(gap:Long,repeated:Boolean,thermal:Int) {
        recent.duration(gap)
        intervals++
        if(repeated)unchanged++
        if(gap>50_000_000L)longGaps++
        if(gap>longestNs)longestNs=gap
        if(thermal in 0..6 && thermal>peakSeverity)peakSeverity=thermal
    }
    internal fun clear(w:Int=0,h:Int=0,rate:Int=0) {
        intervals=0L
        unchanged=0L
        longGaps=0L
        longestNs=0L
        peakSeverity=-1
        recent.reset()
        width=w
        height=h
        hz=rate
    }
}

/** Last 240 matching samples. No allocation or sorting in the renderer. */
class SceneRange {
    private val samples = LongArray(240)
    var count = 0
        private set
    var worstUs = 0L
        private set
    private var next = 0

    internal fun record(us:Long) {
        if (us < 0) return
        if (us > worstUs) worstUs = us
        samples[next] = us
        if (count < samples.size) count++
        if (++next == samples.size) next = 0
    }

    /** Export only. The worst value above spans the whole measurement. */
    fun sortedUs() = samples.copyOf(count).also { it.sort() }
}

/**
 * Consecutive display callbacks on the same live surface. The crossing
 * sample itself plus following callbacks for 400 ms form a local window.
 * An overlapping weather change and descent belong in both groups.
 */
class SceneIntervals {
    val intervals = SceneRange()
    val builderCpu = SceneRange()
    var crossings = 0L
        private set
    var from = 0
        private set
    var to = 0
        private set
    var pairs = 0L
        private set
    var gaps = 0L
        private set
    var samePresent = 0L
        private set
    var overBudget = 0L
        private set
    var missedPeriods = 0L
        private set
    var worstPreviousBuilderUs = -1L
        private set
    var worstPreviousPrepUs = 0L
        private set
    var worstPreviousJniUs = 0L
        private set
    private var edge = 0L
    private var tracking = false

    internal fun observe(vsync:Long, previous:Int, current:Int):Boolean {
        if (previous != current) {
            crossings++
            from = previous
            to = current
            tracking = true
            edge = vsync
        }
        return tracking && vsync - edge <= 400_000_000L
    }

    internal fun interrupt() { tracking = false }

    internal fun record(gap:Long, repeated:Boolean, hz:Int, builderUs:Long, priorBuilder:Long,
                        priorPrep:Long, priorJni:Long) {
        if (gap/1000L > intervals.worstUs) {
            worstPreviousBuilderUs = priorBuilder
            worstPreviousPrepUs = priorPrep
            worstPreviousJniUs = priorJni
        }
        intervals.record(gap/1000L)
        builderCpu.record(builderUs)
        pairs++
        if (repeated) samePresent++
        if (gap > StallFlightLog.ACTIVE_FREEZE_THRESHOLD_US*1000L) gaps++
        if (hz in 1..1000) {
            val period = 1_000_000_000L / hz
            // Allow small phase errors from a rounded display rate. Count
            // missed vsync periods separately from repeated present counters.
            if (gap > period+period/100) overBudget++
            if (gap >= period+period/2) missedPeriods += (gap-period/2)/period
        }
    }
}
