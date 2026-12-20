package com.shamelessabyss.vesperwake.core

fun checkHighVisibilityControls() {
    val plain=ControlProfile()
    val bright=highVisibilityControls(plain)
    check(bright==plain.copy(sizeDp=68,opacity=92,reduceWeatherMotion=true))
    check(plain==ControlProfile() && plain.sizeDp==66 && plain.opacity==72 && plain.deadZonePercent==15 && plain.fixed && !plain.reduceWeatherMotion)
    val custom=ControlProfile(sizeDp=74,opacity=98,deadZonePercent=32,sensitivity=147,
        activationStart=45,activationWidth=22,fixed=true,mirrored=true,pinch=false,
        autoMine=true,haptics=false,autoHop=true,immersive=true,compactLandscape=true,cameraPeek=true,
        holdBuildAim=true,reduceWeatherMotion=false)
    check(highVisibilityControls(custom)==custom.copy(reduceWeatherMotion=true))
    var cases=0
    for(size in listOf(Int.MIN_VALUE,34,64,68,76,Int.MAX_VALUE))
        for(opacity in listOf(Int.MIN_VALUE,35,90,92,100,Int.MAX_VALUE))
            for(side in listOf(false,true)) {
                val before=custom.copy(sizeDp=size,opacity=opacity,mirrored=side,fixed=!side,
                    deadZonePercent=if(side) Int.MIN_VALUE else Int.MAX_VALUE,
                    sensitivity=if(side) Int.MAX_VALUE else Int.MIN_VALUE,activationStart=100,
                    activationWidth=1).normalized()
                val after=highVisibilityControls(before)
                check(after.sizeDp in 68..76 && after.sizeDp>=before.sizeDp)
                check(after.opacity in 92..100 && after.opacity>=before.opacity)
                check(after.reduceWeatherMotion && highVisibilityControls(after)==after)
                check(after.copy(sizeDp=before.sizeDp,opacity=before.opacity,
                    reduceWeatherMotion=before.reduceWeatherMotion)==before)
                cases++
            }
    val malformed=custom.copy(sizeDp=-1,opacity=200,deadZonePercent=100,sensitivity=-4,
        activationStart=900,activationWidth=-5)
    check(highVisibilityControls(malformed)==malformed.normalized().copy(sizeDp=68,reduceWeatherMotion=true))
    check(cases==72)
    println("HIGH_VISIBILITY_CONTROLS_PASS: $cases profile cases; monotonic visibility, idempotence, preserved normalized options and defaults")
}
fun main()=checkHighVisibilityControls()
