package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas

/** Device-independent test entry for actual Android offscreen Canvas once run on Android. */
internal fun Instrumentation.qualifyWetLampNative(qualifiedWet:Boolean=true) {
    runOnMainSync {
        val w=96; val h=84
        val x=48f; val y=42f
        val painter=InstalledLampPainter()
        fun pixels(tile:Float,exposed:Boolean):IntArray {
            val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
            try {
                val c=Canvas(bitmap); val saved=c.saveCount
                check(painter.draw(c,x,y,tile,exposed) && c.saveCount==saved)
                return IntArray(w*h).also { bitmap.getPixels(it,0,w,0,0,w,h) }
            } finally { bitmap.recycle() }
        }
        val dry=pixels(48f,false)
        val wet=pixels(48f,qualifiedWet)
        val replay=pixels(48f,qualifiedWet)
        check(replay.contentEquals(wet)) { "Stationary reflection changed between identical calls" }
        var touched=0
        for(i in wet.indices) if(dry[i]!=wet[i]) {
            val px=i%w; val py=i/w
            check(px in 37..58 && py in 47..50) { "Wet accent escaped lower fitting: $px,$py" }
            check(dry[i] ushr 24>=240 && wet[i] ushr 24>=240) { "Wet accent lit empty background" }
            touched++
        }
        check(touched>=12) { "Wet housing mark not distinguishable in offscreen capture" }
        check(pixels(27.999f,false).contentEquals(pixels(27.999f,true))) { "Tint appeared under 28px fallback" }
    }
}
