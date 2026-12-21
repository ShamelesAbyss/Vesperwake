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

    fun interrupt() { lastPresent = 0L }

    fun record(vsyncNs:Long, session:Long, proof:LongArray, frame:Long, prepUs:Long, jniUs:Long) {
        if (proof.size < 4 || proof[0] != 1L || proof[2] == 0L || proof[3] <= 0L) {
            interrupt()
            return
        }
        if (lastPresent != 0L && lastSession == session && lastEpoch == proof[1] &&
            lastGeneration == proof[2] && lastPresent <= proof[3] &&
            frame == lastFrame+1 && vsyncNs > lastVsync) {
            val gap = vsyncNs-lastVsync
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
        }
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
