package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas

internal fun verifyCampFootprintCanvas() {
    val bitmap=Bitmap.createBitmap(114,78,Bitmap.Config.ARGB_8888)
    val background=0xff151222.toInt()
    val painter=CampFootprintPainter()
    try {
        val c=Canvas(bitmap)
        fun count(l:Int,t:Int,r:Int,b:Int,color:Int):Int=(t until b).sumOf { y ->
            (l until r).count { x -> bitmap.getPixel(x,y)==color }
        }
        bitmap.eraseColor(background)
        check(painter.draw(c,16f,12f,36f,110f,68f,ready=true))
        check(count(16,12,52,48,0xffd7eed0.toInt())>8)
        check(count(52,12,88,48,0xffd7eed0.toInt())>8)
        check(bitmap.getPixel(34,30)==background && bitmap.getPixel(70,30)==background)
        check(bitmap.getPixel(4,12)==background && bitmap.getPixel(89,28)==background)
        bitmap.eraseColor(background)
        check(painter.draw(c,16f,12f,36f,110f,68f,ready=false))
        check(count(16,12,52,48,0xffffc7cc.toInt())>8 && count(52,12,88,48,0xffffc7cc.toInt())>8)
        check(count(0,0,114,78,0xffd7eed0.toInt())==0)
        for((left,top) in listOf(39f to 12f,16f to 33f,Float.NaN to 5f,-1f to 12f)) {
            bitmap.eraseColor(background)
            check(!painter.draw(c,left,top,36f,110f,68f,ready=true))
            check(count(0,0,114,78,background)==114*78)
        }
    } finally { bitmap.recycle() }
}
