package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas

internal fun verifyTrailFlagCanvas() {
    val flag=TrailFlagPainter()
    val b=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888)
    val pixels=IntArray(4096)
    val inkDark=0xff161124.toInt()
    try {
        val canvas=Canvas(b)
        fun draw(background:Int,unit:Float,route:Boolean):IntArray {
            b.eraseColor(background)
            check(flag.draw(canvas,24.5f,44.5f,unit,route))
            b.getPixels(pixels,0,64,0,0,64,64)
            return pixels.copyOf()
        }
        for(background in intArrayOf(0xfff3cf8c.toInt(),0xffd0eaff.toInt(),0xff282031.toInt())) {
            val tiny=draw(background,8f,true)
            check(tiny[43*64+24]!=background && tiny[43*64+23]!=background)
            val route=draw(background,32f,true)
            val ordinary=draw(background,32f,false)
            check(route[38*64+24]==0xffffd787.toInt())
            check(ordinary[38*64+24]==0xffb2eafb.toInt())
            check(route.count{it==inkDark}>0 && ordinary.count{it==inkDark}>0)
            check((18..30).any{y->(31..36).any{x ->
                val at=y*64+x
                route[at]==0xffffd787.toInt() && ordinary[at]==background
            }}) { "The route shape must differ from the normal flag without relying on hue" }
            for(i in route.indices) if(route[i]!=background || ordinary[i]!=background)
                check(i%64 in 20..39 && i/64 in 20..45) { "Flag escaped its local paint box" }
        }
        b.eraseColor(0)
        check(!flag.draw(canvas,24f,44f,Float.NaN,true))
        b.getPixels(pixels,0,64,0,0,64,64)
        check(pixels.all{it==0})
    } finally { b.recycle() }
}
