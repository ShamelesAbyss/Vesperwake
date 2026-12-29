package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import com.shamelessabyss.vesperwake.core.HotbarGlyph

/** Detached native painter evidence; not a keyboard/device or TalkBack run. */
internal fun verifyHotbarFocusPaint() {
    val image=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888)
    val painter=HotbarGlyphPainter()
    val pixels=IntArray(96*96)
    fun colors(selected:Boolean,focused:Boolean):Pair<Int,Int> {
        image.eraseColor(0)
        painter.draw(Canvas(image),8f,8f,80f,HotbarGlyph.MOSS,selected,false,focused)
        image.getPixels(pixels,0,96,0,0,96,96)
        return pixels.count { it==0xffffd6a5.toInt() } to pixels.count { it==0xffa9e7ce.toInt() }
    }
    try {
        check(colors(false,false)==(0 to 0))
        val selection=colors(true,false)
        check(selection.first>50 && selection.second==0)
        val cursor=colors(false,true)
        check(cursor.first==0 && cursor.second>25)
        val both=colors(true,true)
        check(both.first>25 && both.second>25)
        image.eraseColor(0)
        painter.draw(Canvas(image),8f,8f,80f,HotbarGlyph.MOSS,false,false,pressed=true)
        image.getPixels(pixels,0,96,0,0,96,96)
        check(pixels.count { it==0xffa7ffeb.toInt() }>25)
        check(pixels[8*96+8]==0 && pixels[14*96+14]==0)
        check(pixels[14*96+48]!=0)
    } finally { image.recycle() }
}
