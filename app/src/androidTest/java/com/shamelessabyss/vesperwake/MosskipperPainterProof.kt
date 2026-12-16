package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color

/** Detached Canvas coverage; not an Android gameplay capture or controller proof. */
internal fun verifyMosskipperPainter() {
    val painter=MosskipperPainter()
    for(left in listOf(false,true)) {
        val image=Bitmap.createBitmap(120,96,Bitmap.Config.ARGB_8888)
        try {
            val canvas=Canvas(image)
            val original=canvas.saveCount
            painter.draw(canvas,60f,70f,80f,left)
            check(canvas.saveCount==original)
            val eyeX=if(left) 41 else 79
            check(image.getPixel(eyeX,40)==MosskipperPainter.EYE)
            check(image.getPixel(119-eyeX,40)!=MosskipperPainter.EYE)
            var pixels=0
            var primary=0
            for(y in 0 until image.height) for(x in 0 until image.width) {
                val rgba=image.getPixel(x,y)
                if(Color.alpha(rgba)!=0) {
                    check(x in 28..91 && y in 19..70) { "Silhouette left its ground footprint: $x,$y" }
                    pixels++
                    if(rgba==MosskipperPainter.BODY) primary++
                }
            }
            check(pixels in 650..2000 && primary>150)
            image.eraseColor(Color.TRANSPARENT)
            painter.draw(canvas,Float.NaN,70f,80f,left)
            painter.draw(canvas,60f,Float.POSITIVE_INFINITY,80f,left)
            painter.draw(canvas,60f,70f,0f,left)
            check(canvas.saveCount==original)
            for(y in 0 until image.height) for(x in 0 until image.width)
                check(image.getPixel(x,y)==Color.TRANSPARENT)
        } finally {
            image.recycle()
        }
    }
}
