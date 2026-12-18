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
        val initialMatrix=canvas.matrix
        val initialClip=canvas.clipBounds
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
        fun render(warning:Boolean,extension:Float?=null):IntArray {
            image.eraseColor(Color.TRANSPARENT)
            if(extension==null) painter.draw(canvas,73f,73f,88f,warning)
            else painter.draw(canvas,73f,73f,88f,warning,extension)
            check(canvas.saveCount==initial)
            check(canvas.matrix==initialMatrix && canvas.clipBounds==initialClip)
            return IntArray(image.width*image.height).also {
                image.getPixels(it,0,image.width,0,0,image.width,image.height)
            }
        }
        val defaultWarning=render(true)
        val defaultGuard=render(false)
        fun ambient(warning:Boolean,scuttle:Float=0f,lift:Float=0f):IntArray {
            image.eraseColor(Color.TRANSPARENT)
            painter.draw(canvas,73f,73f,88f,warning,scuttle=scuttle,ambientMantleLift=lift)
            check(canvas.saveCount==initial)
            check(canvas.matrix==initialMatrix && canvas.clipBounds==initialClip)
            check(image.getPixel(93,56)==GlassbackPainter.EYE)
            return IntArray(image.width*image.height).also {
                image.getPixels(it,0,image.width,0,0,image.width,image.height)
            }
        }
        val raised=ambient(false,lift=1f/64f)
        check(!raised.contentEquals(defaultGuard))
        check((58*image.width until raised.size).all { raised[it]==defaultGuard[it] })
        check(ambient(true,lift=1f/64f).contentEquals(defaultWarning))
        check(ambient(false,scuttle=.5f,lift=1f/64f).contentEquals(ambient(false,scuttle=.5f)))
        check(ambient(false,lift=Float.NaN).contentEquals(defaultGuard))
        val zeroExtensions=listOf(0f,-0f,-1f,Float.NaN,Float.NEGATIVE_INFINITY,Float.POSITIVE_INFINITY)
        for(extension in zeroExtensions) check(defaultWarning.contentEquals(render(true,extension)))
        for(extension in zeroExtensions+listOf(.5f,1f,2f))
            check(defaultGuard.contentEquals(render(false,extension)))
        val middleWarning=render(true,.5f)
        val extendedWarning=render(true,1f)
        check(extendedWarning.contentEquals(render(true,2f)))
        fun top(pixels:IntArray)=pixels.indexOfFirst { Color.alpha(it)!=0 }/image.width
        fun bottom(pixels:IntArray)=pixels.indexOfLast { Color.alpha(it)!=0 }/image.width
        check(top(extendedWarning)<top(middleWarning) && top(middleWarning)<top(defaultWarning))
        check(bottom(extendedWarning)==bottom(defaultWarning))
        // Opaque shell, mantle, facets, rim, talons and eye retain exactly the same pixel masks.
        val fixedColors=setOf(0xff724451.toInt(),0xff442b3b.toInt(),GlassbackPainter.WARN_PLATE,
            0xffefad8b.toInt(),0xffefb092.toInt(),0xff21182c.toInt(),GlassbackPainter.EYE)
        var fixedArea=0
        for(i in defaultWarning.indices) {
            if(defaultWarning[i] in fixedColors || extendedWarning[i] in fixedColors) {
                check(defaultWarning[i]==extendedWarning[i]) { "Crest extension changed the shell area" }
                fixedArea++
            }
            // The old crest's lowest vertex is above row 45; the lower body and floor cannot move.
            if(i/image.width>=45) check(defaultWarning[i]==extendedWarning[i])
        }
        check(fixedArea>100)
        image.eraseColor(Color.TRANSPARENT)
        painter.draw(canvas,Float.NaN,73f,88f,false)
        painter.draw(canvas,73f,Float.POSITIVE_INFINITY,88f,true)
        painter.draw(canvas,73f,73f,0f,true)
        for(extension in zeroExtensions+listOf(.5f,1f,2f)) {
            painter.draw(canvas,Float.NaN,73f,88f,true,extension)
            painter.draw(canvas,73f,Float.POSITIVE_INFINITY,88f,true,extension)
            painter.draw(canvas,73f,73f,0f,true,extension)
        }
        check(canvas.saveCount==initial)
        check(canvas.matrix==initialMatrix && canvas.clipBounds==initialClip)
        for(y in 0 until image.height) for(x in 0 until image.width)
            check(image.getPixel(x,y)==Color.TRANSPARENT)
    } finally {
        image.recycle()
    }
}
