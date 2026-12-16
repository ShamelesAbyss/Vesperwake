package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import kotlin.math.abs

/** Actual retained Android path on a fixed offscreen surface, separate from the game renderer. */
internal fun Instrumentation.qualifyWindwardApronNative() {
    runOnMainSync {
        val painter=SteppeSplinterPainter()
        val a=Bitmap.createBitmap(96,64,Bitmap.Config.ARGB_8888)
        val b=Bitmap.createBitmap(96,64,Bitmap.Config.ARGB_8888)
        val reject=Bitmap.createBitmap(96,64,Bitmap.Config.ARGB_8888)
        try {
            painter.draw(Canvas(a),0,20f,46f,40f)
            painter.draw(Canvas(b),1,20f,46f,40f)
            painter.draw(Canvas(reject),0,20f,46f,257f)
            painter.draw(Canvas(reject),0,20f,46f,13f)
            fun matte(pixel:Int):Boolean = pixel ushr 24 >=220 &&
                abs((pixel ushr 16 and 255)-60)<=4 &&
                abs((pixel ushr 8 and 255)-103)<=4 && abs((pixel and 255)-112)<=4
            fun sample(bitmap:Bitmap,from:Int,to:Int):Int {
                var count=0
                for(y in 42..45) for(x in from..to) if(matte(bitmap.getPixel(x,y))) count++
                return count
            }
            // The older facet is bounded in +/- .31 of the tile. Inspect only outside it.
            val left=sample(a,21,26); val mirror=sample(b,53,58)
            check(left>=4 && mirror>=4 && abs(left-mirror)<=3)
            check(sample(b,21,26)==0 && sample(a,53,58)==0) { "Apron lost its same-tile mirrored outline." }
            for(x in 0 until 96) for(y in 0 until 64) check(reject.getPixel(x,y)==0)
        } finally { a.recycle(); b.recycle(); reject.recycle() }
    }
}
