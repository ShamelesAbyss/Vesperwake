package com.shamelessabyss.vesperwake.core

/** Main-thread one-shot for one SoundPool owner. Muting or pausing does not invalidate loaded effects. */
class EffectWarmup {
    private var requested=false
    fun claim(foreground:Boolean,enabled:Boolean):Boolean {
        if(requested || !foreground || !enabled) return false
        requested=true
        return true
    }
}
