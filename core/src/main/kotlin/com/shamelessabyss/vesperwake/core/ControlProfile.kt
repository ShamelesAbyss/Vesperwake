package com.shamelessabyss.vesperwake.core

/** Small canonical control preferences. UI persistence is intentionally outside the world save. */
data class ControlProfile(
    val sizeDp:Int=66, val opacity:Int=72, val deadZonePercent:Int=15, val sensitivity:Int=100,
    val activationStart:Int=61, val activationWidth:Int=42, val fixed:Boolean=true, val mirrored:Boolean=false,
    val pinch:Boolean=false, val autoMine:Boolean=true, val haptics:Boolean=true, val autoHop:Boolean=false,
    val immersive:Boolean=false, val compactLandscape:Boolean=false, val cameraPeek:Boolean=false,
    val stickJump:Boolean=true,
    val holdBuildAim:Boolean=false, val reduceWeatherMotion:Boolean=false,
    val dragAnywhere:Boolean=true, val aimSensitivity:Int=100, val smoothMovement:Boolean=true,
    val wideStart:Int=0, val wideWidth:Int=0,
    val jumpThreshold:Int=60,val autoSwing:Boolean=true,val offsetCursor:Boolean=false,
    val followThumb:Boolean=true, val stickDown:Boolean=true, val downThreshold:Int=65,
    val restingGuide:Boolean=true
) {
    fun normalized()=copy(
        jumpThreshold=jumpThreshold.coerceIn(40,90), downThreshold=downThreshold.coerceIn(40,90),
        sizeDp=sizeDp.coerceIn(34,76), opacity=opacity.coerceIn(35,100),
        deadZonePercent=deadZonePercent.coerceIn(5,50), sensitivity=sensitivity.coerceIn(50,175),
        activationStart=activationStart.coerceIn(42,82), activationWidth=activationWidth.coerceIn(18,48),
        aimSensitivity=aimSensitivity.coerceIn(50,175),
        wideStart=if(wideStart==0) 0 else wideStart.coerceIn(42,82),
        wideWidth=if(wideWidth==0) 0 else wideWidth.coerceIn(18,48)
    )
    fun top(expanded:Boolean)=if(expanded && wideStart!=0) wideStart else activationStart
    fun side(expanded:Boolean)=if(expanded && wideWidth!=0) wideWidth else activationWidth
}
