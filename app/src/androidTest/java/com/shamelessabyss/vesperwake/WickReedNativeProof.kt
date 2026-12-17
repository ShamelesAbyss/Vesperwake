package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import kotlin.math.abs
import kotlin.math.max

/**
 * Actual WickReedPainter into fixed Android offscreen bitmaps.
 * No Activity, screen capture, save, resource search, hardware or performance claim.
 */
internal fun Instrumentation.qualifyWickReedsNative():Bundle {
    val result=Bundle()
    runOnMainSync {
        val painter=WickReedPainter()
        val w=96; val h=80
        val left=28f; val ground=56f; val tile=40f
        val pivot=(left+tile/2).toInt()
        val normal=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val reflected=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val rejected=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val tiny=Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888)
        try {
            fun draw(image:Bitmap,variant:Int,x:Float,y:Float,u:Float) {
                val c=Canvas(image)
                val start=c.saveCount
                painter.draw(c,variant,x,y,u)
                check(c.saveCount==start){ "A retained matrix or clip leaked from reed stamp" }
            }
            draw(normal,0,left,ground,tile)
            draw(reflected,1,left,ground,tile)
            // An absent variant, invalid-size cases, or invalid coordinates must not paint.
            draw(rejected,-1,left,ground,tile)
            draw(rejected,2,left,ground,tile)
            draw(rejected,0,left,ground,13.999f)
            draw(rejected,0,left,ground,0f)
            draw(rejected,0,left,ground,Float.NaN)
            draw(rejected,0,left,ground,257f)
            draw(rejected,0,Float.NEGATIVE_INFINITY,ground,tile)
            draw(rejected,0,left,Float.NaN,tile)
            draw(tiny,0,0f,7f,8f)
            fun visible(pixel:Int)=pixel ushr 24>=24
            fun similar(pixel:Int,target:Int)=pixel ushr 24>220 &&
                abs((pixel ushr 16 and 255)-(target ushr 16 and 255))<=3 &&
                abs((pixel ushr 8 and 255)-(target ushr 8 and 255))<=3 &&
                abs((pixel and 255)-(target and 255))<=3
            var ink0=0; var ink1=0; var visibleDifference=0
            var mirrorIntersection=0; var mirrorUnion=0
            var matte=0; var rib=0
            for(y in 0 until h) for(x in 0 until w) {
                val px=normal.getPixel(x,y); val mx=reflected.getPixel(x,y)
                val a=visible(px); val b=visible(mx)
                if(a || b) check(y<ground && x in left.toInt() until (left+tile).toInt()) {
                    "Matte reed colored a sample below ground or beyond the anchor tile: $x,$y"
                }
                if(a) ink0++
                if(b) ink1++
                if(a!=b) visibleDifference++
                val mirrorX=2*pivot-1-x
                val paired=mirrorX in 0 until w && visible(reflected.getPixel(mirrorX,y))
                if(a && paired) mirrorIntersection++
                if(a || paired) mirrorUnion++
                if(similar(px,0x528775)) matte++
                if(similar(px,0x9bc4a5)) rib++
                check(rejected.getPixel(x,y)==0) { "Absent or invalid stamp changed its transparent control." }
            }
            for(y in 0..7) for(x in 0..7) check(tiny.getPixel(x,y)==0){ "Below-budget canvas changed." }
            check(ink0>=40 && ink1>=40 && matte>=15 && rib>=4) { "Actual colors failed: $ink0/$ink1, matte=$matte rib=$rib" }
            check(abs(ink0-ink1)*100<=max(ink0,ink1)*8) { "Horizontal reflection changed covered area: $ink0/$ink1" }
            check(visibleDifference>=18) { "Variants have the same silhouette in the original orientation" }
            check(mirrorIntersection*100>=mirrorUnion*85) { "Mirrored overlap $mirrorIntersection/$mirrorUnion" }
            result.putString("wickReedPixels","ink=$ink0/$ink1 matte=$matte rib=$rib asymmetric=$visibleDifference mirror=$mirrorIntersection/$mirrorUnion")
        } finally {
            normal.recycle(); reflected.recycle(); rejected.recycle(); tiny.recycle()
        }
    }
    return result
}
