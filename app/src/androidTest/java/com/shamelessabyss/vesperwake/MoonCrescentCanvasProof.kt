package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas

/** Tests native software Canvas compositing, not a live scene or GPU benchmark. */
internal fun verifyMoonCrescentCanvas() {
    val moon=MoonCrescentPainter()
    val bitmap=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888)
    try {
        val canvas=Canvas(bitmap)
        for(sky in intArrayOf(0xff15102a.toInt(),0xff0c192d.toInt())) {
            bitmap.eraseColor(sky)
            moon.draw(canvas,32f,32f,12f,.1)
            val full=bitmap.getPixel(17,32)
            check(full==0xfff0dcf3.toInt()) { "The nightside crescent disappeared" }
            check(bitmap.getPixel(36,32)==sky && bitmap.getPixel(56,28)==sky) {
                "The cutout painted over the sky"
            }
            bitmap.eraseColor(sky)
            moon.draw(canvas,32f,32f,12f,.60)
            val twilight=bitmap.getPixel(17,32)
            check(twilight!=full && twilight!=sky)
            bitmap.eraseColor(sky)
            moon.draw(canvas,32f,32f,12f,1.0)
            for(y in 0 until bitmap.height) for(x in 0 until bitmap.width) check(bitmap.getPixel(x,y)==sky)
        }
    } finally { bitmap.recycle() }
}
