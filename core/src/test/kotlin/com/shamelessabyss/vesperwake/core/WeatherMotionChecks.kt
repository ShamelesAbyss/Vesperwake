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
    println("WEATHER_MOTION_HOST_PASS defaults, all tiers, exact tile threshold, redraw timings unchanged")
}
