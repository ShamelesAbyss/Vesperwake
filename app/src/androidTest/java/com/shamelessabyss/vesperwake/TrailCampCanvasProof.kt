package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas

/** Native software Canvas only; no live scene, lighting-performance or hardware claim. */
internal fun verifyTrailCampCanvas() {
    val background=0xff51465e.toInt()
    val shade=0xff251f31.toInt()
    val roof=0xffb87776.toInt()
    val stitch=0xffcdbfd6.toInt()
    val oldFalseGlow=0xffffd58b.toInt()
    val actualLamp=0xfff2d3a0.toInt()
    val painter=TrailCampPainter()

    for(tile in listOf(12f,24f,40f)) {
        val bitmap=Bitmap.createBitmap(150,120,Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(background)
            val canvas=Canvas(bitmap)
            check(!painter.draw(canvas,Float.NaN,56f,tile))
            check(bitmap.getPixel(48,55)==background)
            check(painter.draw(canvas,24f,56f,tile))
            val pixels=IntArray(bitmap.width*bitmap.height)
            bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
            check(roof in pixels && shade in pixels && (stitch in pixels)==(tile>=18f))
            check(oldFalseGlow !in pixels && actualLamp !in pixels)
            check(bitmap.getPixel(0,0)==background && bitmap.getPixel(149,119)==background)
            check(InstalledLampPainter().draw(canvas,110f,32f,tile))
            bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
            check(actualLamp in pixels && oldFalseGlow !in pixels)
        } finally { bitmap.recycle() }
    }
}
