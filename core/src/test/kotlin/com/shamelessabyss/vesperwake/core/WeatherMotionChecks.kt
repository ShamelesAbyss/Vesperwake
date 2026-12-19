package com.shamelessabyss.vesperwake.core

fun checkWeatherMotion() {
    check(!ControlProfile().reduceWeatherMotion)
    check(ControlProfile(reduceWeatherMotion=true).normalized().reduceWeatherMotion)
    for ((tier,count) in CosmeticTier.entries.zip(listOf(48,20,4))) {
        check(tier.rainStreaks(false)==count && tier.rainStreaks(true)==0)
        check(!tier.wetLampAccent(true,40f))
        check(!tier.wetLampAccent(false,27.99f))
        check(tier.wetLampAccent(false,28f)==(tier==CosmeticTier.FULL))
    }
    check(CosmeticTier.entries.map{it.redrawDelayMs}==listOf(0L,22L,33L))
    var active=0
    var idle=0
    for(y in -32..32) for(x in -32..32) for(tick in 0L until 48L) {
        val frame=RainSurfaceImpact.frame(tick,x,y,eligible=true)
        check(frame in -1..4)
        check(frame==RainSurfaceImpact.frame(tick+24,x,y,eligible=true))
        if(frame<0) idle++ else active++
        check(RainSurfaceImpact.frame(tick,x,y,eligible=false)==-1)
    }
    check(active>0 && idle>active) { "Rain impacts should be deterministic and sparse" }
    for(tick in listOf(Long.MIN_VALUE,Long.MAX_VALUE))
        check(RainSurfaceImpact.frame(tick,7,-11,true)==RainSurfaceImpact.frame(tick,7,-11,true))
    println("WEATHER_MOTION_HOST_PASS quality gates, sparse deterministic rain impacts, tile threshold, redraw timings")
}
