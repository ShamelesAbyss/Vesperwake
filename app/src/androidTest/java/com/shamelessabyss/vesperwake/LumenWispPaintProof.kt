package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas

/** Exact native offscreen pixels: only when the Android test is executed. */
internal fun Instrumentation.qualifyLumenWispNativePaint() {
    runOnMainSync {
        val edge=48
        val painter=LumenWispPainter()
        fun picture(settled:Boolean,size:Float=32f,x:Float=24f,clip:Boolean=false):IntArray {
            val b=Bitmap.createBitmap(edge,edge,Bitmap.Config.ARGB_8888)
            try {
                val canvas=Canvas(b)
                if(clip) canvas.clipRect(24f,0f,edge.toFloat(),edge.toFloat())
                val before=canvas.saveCount
                check(painter.draw(canvas,x,24f,size,settled)==(x.isFinite() && size>=8f))
                check(canvas.saveCount==before)
                return IntArray(edge*edge).also { b.getPixels(it,0,edge,0,0,edge,edge) }
            } finally { b.recycle() }
        }
        fun IntArray.alpha(x:Int,y:Int)=this[y*edge+x] ushr 24
        val flying=picture(false)
        val rest=picture(true)
        check(flying.alpha(24,17)>0 && flying.alpha(24,31)==0)
        check(rest.alpha(24,17)==0 && rest.alpha(24,31)>0)
        check(flying.contentEquals(picture(false)) && rest.contentEquals(picture(true)))
        for(y in 0 until edge) for(x in 0 until edge)
            if(x !in 14..33 || y !in 15..33) check(flying.alpha(x,y)==0 && rest.alpha(x,y)==0)
        check(picture(true,7f).all{it==0} && picture(false,x=Float.NaN).all{it==0})
        check(picture(true,8f).any{it!=0})
        val clipped=picture(true,clip=true)
        check(clipped.withIndex().none{(i,pixel)->i%edge<24 && pixel!=0})
        check(clipped.any{it!=0})
    }
}
