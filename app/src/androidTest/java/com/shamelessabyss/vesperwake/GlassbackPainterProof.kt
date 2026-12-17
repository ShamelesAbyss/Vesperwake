package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color

/** Detached Canvas evidence only. Passing would not validate an attack or native game capture. */
internal fun verifyGlassbackPainter() {
    val painter=GlassbackPainter()
    val image=Bitmap.createBitmap(146,100,Bitmap.Config.ARGB_8888)
    try {
        val canvas=Canvas(image)
        val initial=canvas.saveCount
        val ridgeWindows=listOf(54..60,72..79,90..96)
        val bodyPalette=0xff2c233d.toInt()
        for(warn in listOf(false,true)) {
            image.eraseColor(Color.TRANSPARENT)
            painter.draw(canvas,73f,73f,88f,warn)
            check(canvas.saveCount==initial)
            // This center lies wholly inside the 2.376px eye radius, not in an AA edge.
            check(image.getPixel(93,56)==GlassbackPainter.EYE)
            var occupied=0
            var primary=0
            var guardOnly=0
            var warnOnly=0
            val required=if(warn) GlassbackPainter.WARN_PLATE else GlassbackPainter.GUARD_PLATE
            for(y in 0 until image.height) for(x in 0 until image.width) {
                val px=image.getPixel(x,y)
                if(Color.alpha(px)!=0) {
                    check(x in 38..108 && y in 24..71) { "Glassback left the original footprint" }
                    occupied++
                }
                if(px==required) primary++
                if(px==bodyPalette) guardOnly++
                if(px==GlassbackPainter.WARN_RIDGE) warnOnly++
            }
            check(occupied in 930..2500 && primary>45)
            check(if(warn) guardOnly==0 && warnOnly>=20 else guardOnly>=100 && warnOnly==0)
            // Geometry, not only tint: each of three peaks occupies a separate region of clear sky.
            for(xs in ridgeWindows) {
                val ridgeArea=(24..32).sumOf { y -> xs.count { x -> image.getPixel(x,y)==GlassbackPainter.WARN_RIDGE } }
                val maskArea=(24..32).sumOf { y -> xs.count { x -> Color.alpha(image.getPixel(x,y))!=0 } }
                if(warn) check(ridgeArea>=3 && maskArea>=5) else check(maskArea==0)
            }
        }
        image.eraseColor(Color.TRANSPARENT)
        painter.draw(canvas,Float.NaN,73f,88f,false)
        painter.draw(canvas,73f,Float.POSITIVE_INFINITY,88f,true)
        painter.draw(canvas,73f,73f,0f,true)
        check(canvas.saveCount==initial)
        for(y in 0 until image.height) for(x in 0 until image.width)
            check(image.getPixel(x,y)==Color.TRANSPARENT)
    } finally {
        image.recycle()
    }
}
