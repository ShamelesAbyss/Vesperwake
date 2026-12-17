package com.shamelessabyss.vesperwake.core

/** Local app draw callback wall-time sampling. Not GPU time or display frame rate. */
class DrawWallSamples(capacity:Int=240) {
    private val durations=FrameWindow(capacity)
    private var eligibleSinceSample=0
    val samples get()=durations.samples
    fun shouldTime(eligible:Boolean):Boolean {
        if(!eligible) return false
        if(++eligibleSinceSample<SAMPLE_STRIDE) return false
        eligibleSinceSample=0
        return true
    }
    fun record(startNanos:Long,endNanos:Long) {
        if(startNanos>=0L && endNanos>=startNanos) durations.duration(endNanos-startNanos)
    }
    fun percentileMs(percent:Int):Int?=durations.percentileMs(percent)
    fun reset() { eligibleSinceSample=0; durations.reset() }
    companion object { const val SAMPLE_STRIDE=8 }
}
