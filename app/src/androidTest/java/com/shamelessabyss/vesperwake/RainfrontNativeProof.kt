package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import com.shamelessabyss.vesperwake.core.RainWindow
import com.shamelessabyss.vesperwake.core.RasterIndex
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.Tile

/** Software Canvas fixture: not a gameplay capture, physical fold or device result. */
internal fun verifyRainfrontCanvasProof() {
    val world=Sandbox.begin(0)
    val left=-386
    val weather=RainWindow.sample(world,left,4)
    check(weather.mixed && weather.raining(1)!=weather.raining(2))
    val wet=if(weather.raining(1)) 0 else 2
    val dry=if(wet==0) 2 else 0
    val rows=12
    val clearSky=RasterIndex.build(IntArray(rows*4),4,rows,world,left,-50)
    val cover=IntArray(rows*4).apply { this[4+wet]=Tile.STONE.ordinal }
    val lowRoof=RasterIndex.build(cover,4,rows,world,left,-50)
    val tint=RainfrontShadePainter()
    val bitmap=Bitmap.createBitmap(96,240,Bitmap.Config.ARGB_8888)
    val baseline=0xff251e37.toInt()
    try {
        val canvas=Canvas(bitmap)
        bitmap.eraseColor(baseline)
        check(tint.draw(canvas,weather,clearSky,rows,4f,0f,20f))
        val wetPixel=4+wet*20+10
        val dryPixel=4+dry*20+10
        check(bitmap.getPixel(wetPixel,16)!=baseline && bitmap.getPixel(dryPixel,16)==baseline)
        check(bitmap.getPixel(wetPixel,160)==baseline && bitmap.getPixel(0,0)==baseline)
        bitmap.eraseColor(baseline)
        check(tint.draw(canvas,weather,lowRoof,rows,4f,0f,20f))
        check(bitmap.getPixel(wetPixel,7)!=baseline && bitmap.getPixel(wetPixel,32)==baseline)
        val unproven=RasterIndex.build(IntArray(rows*4),4,rows)
        check(!tint.draw(canvas,weather,unproven,rows,4f,0f,20f))
        val wholeWet=RainWindow.sample(world,left+wet,2)
        check(!wholeWet.mixed)
        check(!tint.draw(canvas,wholeWet,clearSky,rows,4f,0f,20f))
    } finally { bitmap.recycle() }
}
