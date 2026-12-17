package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

fun checkMirrorMothPose() {
    val p = MirrorMothPose
    check(p.opening(0f)==1f && p.opening(1f)==1f && p.opening(.5f)==0f)
    check(p.opening(Float.NaN)==1f && p.opening(Float.POSITIVE_INFINITY)==1f)
    check(1f-p.opening(.001f)<.00002f && p.opening(.499f)<.00002f)
    check(p.opening(-5f)==1f && p.opening(5f)==1f)
    val edge=0xff7e9bb4.toInt()
    val broad=0xffb9d9eb.toInt()
    check(p.reflectiveColor(edge,broad,0f)==edge && p.reflectiveColor(edge,broad,1f)==broad)
    var prev=0f
    for(i in 0..1024) {
        val d=i/2048f
        val opening=p.opening(.5f+d)
        check(opening in prev..1f && abs(opening-p.opening(.5f-d))<.000001f)
        prev=opening
        check(p.spread(opening,false) in p.MIN_SPREAD..1f)
        check(p.spread(opening,true)==p.FOLDED && p.reflection(opening,true)==1f)
        val reflection=p.reflection(opening,false)
        check(reflection in 0f..opening)
        val color=p.reflectiveColor(edge,broad,reflection)
        check(color ushr 24 == 255)
        for(shift in listOf(0,8,16)) {
            check(((color ushr shift) and 255) in ((edge ushr shift) and 255)..((broad ushr shift) and 255))
        }
    }
}
