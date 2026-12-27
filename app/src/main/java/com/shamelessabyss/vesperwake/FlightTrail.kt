// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import kotlin.math.roundToInt

/** Stylized west/east bearing. The mark follows the horizontal position in FLT1. */
internal class FlightTrail(context:Context):View(context) {
    private var observation:FlightReading?=null
    constructor(context:Context,reading:FlightReading):this(context) {
        observation=reading
    }
    private val brush=Paint()
    private companion object {
        val owl=arrayOf(
            "  b       b  ",
            "  baaaaaaab  ",
            "b abbbbbbbab ",
            "babbybbybbbab",
            " baayyyyaaab ",
            "  baawyaab   ",
            "   bbaaab    ",
            "    bbbby    "
        )
        val moth=arrayOf(
            "b           b",
            "abba b b abba",
            " abwaababwaa ",
            " aawbbybwaa  ",
            "   abbyaab   ",
            "  abbbybbba  ",
            "   aa b aa   ",
            "    y   y    "
        )
    }
    init { importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onDraw(canvas:Canvas) {
        val reading=observation ?: return
        val wings=if(reading.owl)owl else moth
        val u=minOf(height/16,width/69)
        if(u<1)return
        val cy=height/2
        val left=8*u
        val right=width-left
        val pos=if(reading.west)1f-reading.progress else reading.progress
        val x=left+((right-left)*pos).roundToInt()
        val gold=0xfff7c469.toInt()
        val light=0xfffff7d5.toInt()
        val glow=if(reading.owl)0xffd19771.toInt() else 0xffe492da.toInt()
        val shade=if(reading.owl)0xff875269.toInt() else 0xff917bd8.toInt()
        fun mark(at:Int,row:Int,tone:Int,n:Int=1) {
            brush.color=tone
            val y=cy+row*u
            canvas.drawRect(at.toFloat(),y.toFloat(),(at+n*u).toFloat(),(y+u).toFloat(),brush)
        }
        for(col in left until right step 3*u) {
            val ink=if((col<=x)!=reading.west)0xff7de2cb.toInt() else 0xff686386.toInt()
            mark(col,5,ink,2)
        }
        val end=if(reading.west)left else right
        val toward=if(reading.west)-1 else 1
        for(n in 0..2) {
            mark(end-toward*n*u,5+n,gold)
            mark(end-toward*n*u,5-n,gold)
        }
        mark(x,5,light)
        mark(x,4,light)
        wings.forEachIndexed { y,row ->
            row.forEachIndexed { i,dot ->
                if(dot!=' ')mark(x+toward*(i-6)*u,y-6,when(dot){
                    'w'->light;'y'->gold;'a'->glow;else->shade
                })
            }
        }
    }
}
