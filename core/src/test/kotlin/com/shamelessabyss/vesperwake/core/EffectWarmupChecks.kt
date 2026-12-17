package com.shamelessabyss.vesperwake.core

fun checkEffectWarmup() {
    val first=EffectWarmup()
    check(!first.claim(false,false))
    check(!first.claim(true,false))
    check(!first.claim(false,true))
    check(!first.claim(false,false))
    check(first.claim(true,true))
    repeat(3) {
        check(!first.claim(true,false))
        check(!first.claim(false,true))
        check(!first.claim(true,true))
    }
    val replacement=EffectWarmup()
    check(!replacement.claim(false,true))
    check(replacement.claim(true,true))
    check(!replacement.claim(true,true))
    println("EFFECT_WARMUP_PASS muted/background skips, foreground opt-in only once per owner")
}
