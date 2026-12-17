package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import kotlin.math.abs

internal fun verifyCompactLampCanvas() {
    val lamp=InstalledLampPainter()
    val bitmap=Bitmap.createBitmap(24,24,Bitmap.Config.ARGB_8888)
    val pixels=IntArray(24*24)
    try {
        val canvas=Canvas(bitmap)
        fun read():IntArray {
            bitmap.getPixels(pixels,0,24,0,0,24,24)
            return pixels.copyOf()
        }
        for(tile in floatArrayOf(8f,10f,13.99f)) for(center in floatArrayOf(12f,12.5f)) {
            bitmap.eraseColor(0)
            val saved=canvas.saveCount
            check(lamp.draw(canvas,center,center,tile) && canvas.saveCount==saved)
            val dry=read()
            val amber=dry.indices.filter { (dry[it] ushr 24)>=127 && ((dry[it] ushr 16) and 255)>135 }
            check(amber.size>=4)
            check(amber.maxOf{it%24}-amber.minOf{it%24}>amber.maxOf{it/24}-amber.minOf{it/24})
            for(i in dry.indices) if((dry[i] ushr 24)!=0) {
                check(abs((i%24+.5f)-center)<tile/2f && abs((i/24+.5f)-center)<tile/2f)
            }
            bitmap.eraseColor(0)
            check(lamp.draw(canvas,center,center,tile,rainExposed=true) && dry.contentEquals(read()))
        }
        bitmap.eraseColor(0)
        check(!lamp.draw(canvas,12f,12f,7.99f) && read().all{it==0})
    } finally { bitmap.recycle() }
}
