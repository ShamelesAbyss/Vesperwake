package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas

/** Native offscreen geometry test, deliberately ignores foreground color when classifying states. */
internal fun Instrumentation.qualifyBuildTargetNative() {
    runOnMainSync {
        val painter=BuildTargetPainter()
        val ready=Bitmap.createBitmap(80,72,Bitmap.Config.ARGB_8888)
        val blocked=Bitmap.createBitmap(80,72,Bitmap.Config.ARGB_8888)
        val rejected=Bitmap.createBitmap(80,72,Bitmap.Config.ARGB_8888)
        val tiny=Bitmap.createBitmap(24,24,Bitmap.Config.ARGB_8888)
        try {
            fun stamp(bitmap:Bitmap,x:Float,y:Float,unit:Float,valid:Boolean) {
                val c=Canvas(bitmap)
                val state=c.saveCount
                painter.draw(c,x,y,unit,valid)
                check(c.saveCount==state)
            }
            fun present(b:Bitmap,x:Int,y:Int)=b.getPixel(x,y) ushr 24>=64
            stamp(ready,16f,12f,40f,true)
            stamp(blocked,16f,12f,40f,false)
            val corners=listOf(24 to 20,48 to 20,24 to 44,48 to 44)
            check(corners.all { (x,y)->present(ready,x,y) && !present(blocked,x,y) })
            for(y in 29..34) for(x in 33..38) check(!present(ready,x,y))
            check(present(blocked,35,31))
            for(y in 0 until 72) for(x in 0 until 80) if(x !in 16..55 || y !in 12..51) {
                check(ready.getPixel(x,y)==0 && blocked.getPixel(x,y)==0)
            }
            stamp(rejected,16f,12f,7.99f,true); stamp(rejected,16f,12f,257f,false)
            stamp(rejected,Float.NaN,12f,40f,true); stamp(rejected,16f,Float.NEGATIVE_INFINITY,40f,false)
            for(y in 0 until 72) for(x in 0 until 80) check(rejected.getPixel(x,y)==0)
            stamp(tiny,8f,8f,8f,false)
            check(present(tiny,11,11))
            for(y in 0 until 24) for(x in 0 until 24) if(x !in 8..15 || y !in 8..15) {
                check(tiny.getPixel(x,y)==0)
            }
        } finally {
            ready.recycle(); blocked.recycle(); rejected.recycle(); tiny.recycle()
        }
    }
}
