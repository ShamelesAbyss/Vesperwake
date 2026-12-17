package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import com.shamelessabyss.vesperwake.core.*

/** Native painter test source; no game test or screen capture. */
internal fun Instrumentation.qualifyBedlineNative() {
    runOnMainSync {
        val world=Sandbox.begin(0)
        val strata=checkNotNull(StrataWindow().sample(world,15,3))
        val image=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888)
        try {
            val painter=CaveStrataPainter()
            val cx=16
            val edge=strata.elevation(cx-strata.first)+CaveStrata.depth(2)
            check(edge==26 && RegionClimate.at(cx)==Biome.LANTERNFEN)
            val color=CaveStrata.color(Biome.LANTERNFEN,2)
            val coreX=30
            val originY=-(edge-1)*20f
            val canvas=Canvas(image)
            val saved=canvas.saveCount
            painter.draw(canvas,strata,0f,originY,20f)
            check(canvas.saveCount==saved)
            check(image.getPixel(coreX,30)==color) { "Existing lower-band tile-center color changed." }
            check((21..24).any { image.getPixel(coreX,it)!=color }) { "No new matte stripe on lower band." }
            image.eraseColor(0)
            painter.draw(canvas,strata,0f,-(edge-1)*12f,12f)
            check((12..18).all { image.getPixel(18,it)==color }) { "Subpixel bedline was not skipped." }
        } finally { image.recycle() }
    }
}
