package com.shamelessabyss.vesperwake

import android.graphics.Paint
import android.graphics.Typeface

/** Measures the warning copy with the same detail typeface/scale as the Canvas HUD. */
internal fun verifyHazardCaptionFit() {
    val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface=Typeface.DEFAULT }
    for(dp in floatArrayOf(1f,2f,3f)) {
        paint.textSize=12f*dp
        val action=GLASSBACK_WARNING_HUD
        val room=paint.measureText(action)+.1f
        check(paint.breakText(action,true,room,null)==action.length)
        val old="Glassback ring: dodge or take cover"
        check(paint.breakText(old,true,room,null)<old.length)
        val constrained=paint.measureText("Dodge…")+.1f
        val count=paint.breakText(action,true,constrained-paint.measureText("…"),null)
        check(action.substring(0,count).startsWith("Dodge"))
    }
}
