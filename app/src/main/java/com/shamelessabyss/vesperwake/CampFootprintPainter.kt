package com.shamelessabyss.vesperwake

import android.graphics.Canvas

/** The two camp sites share one authoritative verdict; never show a partial "ready" footprint. */
internal class CampFootprintPainter {
    private val site=BuildTargetPainter()

    fun draw(canvas:Canvas,left:Float,top:Float,tile:Float,playWidth:Float,playHeight:Float,ready:Boolean):Boolean {
        if(!left.isFinite() || !top.isFinite() || !tile.isFinite() || tile !in 8f..256f ||
            !playWidth.isFinite() || !playHeight.isFinite() || left<0f || top<0f ||
            left+2f*tile>playWidth || top+tile>playHeight) return false
        site.draw(canvas,left,top,tile,ready)
        site.draw(canvas,left+tile,top,tile,ready)
        return true
    }
}
