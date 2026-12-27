// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** Two flowers on a branch. Filled flowers count recorded quiet visits.
 * A dormant bud and an open flower differ by silhouette as well as colour. */
internal class TrustBranch(context:Context,private val count:Int):View(context) {
    constructor(context:Context):this(context,0)
    private val brush=Paint()
    init {
        require(count in 0..2)
        importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    override fun onDraw(canvas:Canvas) {
        val unit=minOf(height/15,width/63)
        if(unit<1)return
        val x0=(width-63*unit)/2
        val y0=(height-15*unit)/2
        fun ink(x:Int,y:Int,w:Int,h:Int,color:Int) {
            brush.color=color
            val left=x0+x*unit
            val top=y0+y*unit
            canvas.drawRect(left.toFloat(),top.toFloat(),(left+w*unit).toFloat(),
                (top+h*unit).toFloat(),brush)
        }
        val wood=0xff997961.toInt()
        val leaf=0xff509794.toInt()
        val fresh=0xff8be6c0.toInt()
        val bud=0xff9b92b7.toInt()
        val honey=0xffffca68.toInt()
        val light=0xffffefbe.toInt()
        ink(3,10,57,1,wood)
        ink(8,9,47,1,0xffd3a266.toInt())
        for(i in 0..1) {
            val c=19+24*i
            val d=1-2*i
            ink(c,6,1,5,leaf)
            for(j in 0..4) {
                ink(c-d*(9+j),9-j,2,2,leaf)
                ink(c+d*(4+j),10+j/2,2,2,leaf)
            }
            ink(c-d*13,5,2,1,fresh)
            ink(c+d*8,12,2,1,fresh)
            if(i<count) {
                ink(c-1,1,3,8,honey)
                ink(c-4,4,9,2,honey)
                ink(c-3,2,2,5,honey)
                ink(c+2,2,2,5,honey)
                ink(c-1,3,3,3,light)
                ink(c,4,1,1,0xffbf583b.toInt())
                ink(c+5,1,1,1,light)
            } else {
                ink(c-1,4,3,4,bud)
                ink(c,3,1,2,light)
                ink(c-2,6,1,2,leaf)
                ink(c+2,6,1,2,leaf)
            }
        }
        ink(1,9,2,2,honey)
        ink(60,9,2,2,honey)
    }
}
