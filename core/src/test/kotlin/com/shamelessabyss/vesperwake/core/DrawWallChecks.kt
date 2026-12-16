package com.shamelessabyss.vesperwake.core

fun checkDrawWallSamples() {
    val draw=DrawWallSamples(2)
    fun next() {
        repeat(7) {
            check(!draw.shouldTime(false))
            check(!draw.shouldTime(true))
        }
        check(draw.shouldTime(true))
    }
    check(draw.samples==0 && draw.percentileMs(95)==null)
    next(); draw.record(1_000_000,4_500_000)
    check(draw.samples==1 && draw.percentileMs(95)==3)
    next(); draw.record(1,1_001_000_001)
    check(draw.samples==2 && draw.percentileMs(95)==250)
    next(); draw.record(7,7)
    check(draw.samples==2 && draw.percentileMs(50)==0)
    next(); draw.record(11,2)
    check(draw.samples==2 && draw.percentileMs(95)==250)
    repeat(3) { check(!draw.shouldTime(true)) }
    draw.reset()
    check(draw.samples==0 && draw.percentileMs(95)==null)
    next(); draw.record(3,8)
    check(draw.samples==1 && draw.percentileMs(95)==0)
    val intervals=FrameWindow(2)
    intervals.frame(4L); intervals.frame(4L); intervals.frame(2L); intervals.frame(3_000_004L)
    check(intervals.samples==1 && intervals.percentileMs(95)==3)
    println("DRAW_WALL_HOST_PASS every 8 eligible, bounded ring, invalid clock, cap, reset, existing intervals")
}
