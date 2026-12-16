package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import kotlin.math.abs

/** Test-only Android offscreen assertion. No game or physical display claims. */
internal fun Instrumentation.qualifyInstalledLampNative() {
    runOnMainSync {
        verifyCompactLampCanvas()
        val lamp=InstalledLampPainter()
        val a=Bitmap.createBitmap(80,64,Bitmap.Config.ARGB_8888)
        val missing=Bitmap.createBitmap(80,64,Bitmap.Config.ARGB_8888)
        try {
            val c=Canvas(a)
            val saved=c.saveCount
            check(lamp.draw(c,40f,32f,40f))
            check(c.saveCount==saved)
            fun amber(p:Int):Boolean=p ushr 24>=230 &&
                abs((p ushr 16 and 255)-242)<=4 &&
                abs((p ushr 8 and 255)-211)<=4 &&
                abs((p and 255)-160)<=4
            var across=0; var down=0
            for(x in 26..53) if(amber(a.getPixel(x,32))) across++
            for(y in 20..43) if(amber(a.getPixel(40,y))) down++
            check(across>=15 && down in 3..9 && across>=down*2) {
                "Fitted lamp lost its horizontal geometry: width=$across height=$down"
            }
            val unpainted=Canvas(missing)
            check(!lamp.draw(unpainted,40f,32f,Float.NaN))
            check(!lamp.draw(unpainted,40f,32f,257f))
            check(!lamp.draw(unpainted,Float.NEGATIVE_INFINITY,32f,40f))
            check(!lamp.draw(unpainted,40f,32f,7.999f))
            for(y in 0 until 64) for(x in 0 until 80) {
                check(missing.getPixel(x,y)==0)
                if(a.getPixel(x,y) ushr 24>=32) check(x in 20..59 && y in 12..51)
            }
        } finally { a.recycle(); missing.recycle() }
    }
}
