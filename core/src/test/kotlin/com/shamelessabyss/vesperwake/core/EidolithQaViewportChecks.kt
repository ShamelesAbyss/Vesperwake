// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/** Standalone host regression: run this main with EidolithQaViewport.kt. */
fun main() {
    data class Input(val width:Int,val height:Int,val density:Float,val zoom:Float,val oldGaps:Int)
    val samples=listOf(
        Input(540,960,2.75f,1f,65536), Input(960,540,2.75f,1f,65536),
        Input(1080,2400,3f,1.75f,65536), Input(2076,2152,2.75f,1f,0),
        Input(2152,2076,2.75f,2f,57344), Input(500,650,3f,2f,65536), Input(1001,666,2.5f,1f,0)
    )
    fun intersection(a:Int,b:Int,max:Int)=(minOf(max,b)-maxOf(0,a)).coerceAtLeast(0)
    val w=EidolithQaViewport.WIDTH; val h=EidolithQaViewport.HEIGHT
    val pitch=EidolithQaViewport.TILE_PITCH
    fun missing(cols:Int,rows:Int,x:Double,y:Double):Int {
        val left=floor(x).toInt()-cols/2; val top=floor(y).toInt()-rows/2
        val ox=(w/2.0+(left-x)*pitch).roundToInt()
        val oy=(h/2.0+(top-y)*pitch).roundToInt()
        return w*h-intersection(ox,ox+cols*pitch,w)*intersection(oy,oy+rows*pitch,h)
    }
    fun visibleChunkCount(x:Double,y:Double):Int {
        fun span(camera:Double,span:Int,raster:Int):Int {
            val start=floor(camera).toInt()-raster/2
            val pixelStart=(span/2.0+(start-camera)*pitch).roundToInt()
            val first=Math.floorDiv(start+Math.floorDiv(-pixelStart,pitch),8)
            val last=Math.floorDiv(start+Math.floorDiv(span-1-pixelStart,pitch),8)
            return last-first+1
        }
        return span(x,w,EidolithQaViewport.RASTER_COLS)*span(y,h,EidolithQaViewport.RASTER_ROWS)
    }
    check(EidolithQaViewport.fit(2,128)==null && EidolithQaViewport.fit(192,1)==null)
    var checked=0
    for (s in samples) {
        val fit=checkNotNull(EidolithQaViewport.fit(s.width,s.height))
        check(fit.width<=s.width && fit.height<=s.height && 2*fit.width==3*fit.height)
        check(fit.pixelsPerTile==fit.width/(w.toFloat()/pitch))
        val base=max(20f*s.density,max(s.width/70f,s.height/50f))
        val unit=max(base*s.zoom,max(s.width/74f,s.height/58f))
        val oldCols=ceil(s.width/unit).toInt()+4; val oldRows=ceil(s.height/unit).toInt()+4
        var oldGaps=0
        for(ix in -128..127) for(iy in -128..127) {
            val x=ix/8.0; val y=iy/8.0
            if(missing(oldCols,oldRows,x,y)>0) oldGaps++
            check(missing(EidolithQaViewport.RASTER_COLS,EidolithQaViewport.RASTER_ROWS,x,y)==0)
            check(visibleChunkCount(x,y)<=12)
            checked++
        }
        check(oldGaps==s.oldGaps) { "Unexpected control result for $s: $oldGaps" }
    }
    println("Strict viewport fit and coverage: $checked checks passed.")
}
