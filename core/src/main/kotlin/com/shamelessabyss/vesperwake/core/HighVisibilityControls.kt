package com.shamelessabyss.vesperwake.core

/** Draft-only accessibility preset. The caller still owns Apply and persistence. */
fun highVisibilityControls(current:ControlProfile):ControlProfile {
    val normalized=current.normalized()
    return normalized.copy(sizeDp=maxOf(68,normalized.sizeDp),opacity=maxOf(92,normalized.opacity),
        reduceWeatherMotion=true)
}
