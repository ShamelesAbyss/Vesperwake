package com.shamelessabyss.vesperwake.core

/** Small canonical control preferences. UI persistence is intentionally outside the world save. */
data class ControlProfile(
    val sizeDp:Int=53, val opacity:Int=75, val deadZonePercent:Int=18, val sensitivity:Int=100,
    val activationStart:Int=61, val activationWidth:Int=42, val fixed:Boolean=false, val mirrored:Boolean=false,
    val pinch:Boolean=false, val autoMine:Boolean=true, val haptics:Boolean=true, val autoHop:Boolean=false,
    val immersive:Boolean=false, val compactLandscape:Boolean=false, val cameraPeek:Boolean=false,
    val stickJump:Boolean=true,
    val holdBuildAim:Boolean=false, val reduceWeatherMotion:Boolean=false
) {
    fun normalized()=copy(
        sizeDp=sizeDp.coerceIn(34,76), opacity=opacity.coerceIn(35,100),
        deadZonePercent=deadZonePercent.coerceIn(5,50), sensitivity=sensitivity.coerceIn(50,175),
        activationStart=activationStart.coerceIn(42,82), activationWidth=activationWidth.coerceIn(18,48)
    )
}
