// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

fun main() {
    val p=EidolithPlayablePacing()
    val native=EidolithPlayablePacing.Backend.NATIVE_TERRAIN_PRESENT
    val canvas=EidolithPlayablePacing.Backend.CANVAS_TERRAIN_ONLY
    val unknown=EidolithPlayablePacing.Backend.UNKNOWN
    p.conditions(0,120_000,2076,2152)
    for(i in 0..10000) p.completedDraw(i*20_000_000L,native)
    p.conditions(2,120_000,2076,2152)
    check(p.snapshot().let { it.native.intervals==9750L && it.native.observedMs==195000L &&
        it.native.longestMs==195000L && it.native.p95CeilingMs==20 && it.peakThermal==2 &&
        it.canvas.intervals==0L })
    p.conditions(2,60_000,1080,2200)
    for(i in 0..300) p.completedDraw(210_000_000_000L+i*20_000_000L,canvas)
    check(p.snapshot().let { it.displayChanges==1 && it.canvas.observedMs==1000L &&
        it.canvas.intervals==50L && it.native.longestMs==195000L && it.refreshMilliHz==60_000 })
    p.completedDraw(218_000_000_000L,canvas)
    check(p.snapshot().gapsOver1s==1)
    p.completedDraw(218_001_000_000L,unknown)
    p.completedDraw(240_000_000_000L,native)
    check(p.snapshot().let { it.native.observedMs==195000L && it.canvas.observedMs==1000L && it.interruptions==1 })
    val gap=EidolithPlayablePacing()
    for(i in 0..255) gap.completedDraw(i*20_000_000L,native)
    gap.completedDraw(5_900_000_000L,native)
    check(gap.snapshot().let { it.native.intervals==6L && it.native.over250ms==1L &&
        it.native.p95CeilingMs==null && it.native.maxNs==800_000_000L && it.thermalSamples==0 })
    val transition=EidolithPlayablePacing()
    for(i in 0..300) transition.completedDraw(i*20_000_000L,native)
    for(i in 301..601) transition.completedDraw(i*20_000_000L,canvas)
    check(transition.snapshot().let { it.backendTransitions==1 && it.native.intervals==50L && it.canvas.intervals==50L })
    println("EIDOLITH_PLAYABLE_PACING_HOST_PASS: distinct native/Canvas windows, warmup, refresh/resizes, unknown, gap and tail")
}
