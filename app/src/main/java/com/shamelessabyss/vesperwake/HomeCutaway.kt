// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import kotlin.math.min
import kotlin.math.roundToInt

/** A schematic of the three-bay goal, never an assertion about unobserved terrain.
 * The optional six sockets use Loft's real roof-then-floor, west-to-east mask. */
internal class HomeCutaway(context:Context,private val plan:HomePlan,private val after:Int?=null):View(context) {
    private val ink=Paint()
    private val slots=plan.loftMask.takeIf { plan.atHome }
    private val density=resources.displayMetrics.density
    init {
        contentDescription=when {
            slots==null -> "Cabin plan. Three bays with six rear panels, a solid roof and two open sides."
            else -> {
                val mask=after ?: slots
                fun row(start:Int)=(0..2).joinToString(", ") {
                    if(mask and (1 shl (start+it))!=0)"occupied" else "empty"
                }
                (if(after==null)"Current loft." else "Planned loft.")+
                    " West to east. Roof ${row(0)}. Floor ${row(3)}."
            }
        }
    }
    override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
        val w=MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(resolveSize(w,widthMeasureSpec),
            resolveSize((w*.41f).coerceIn(94f*density,164f*density).roundToInt(),heightMeasureSpec))
    }
    override fun onDraw(c:Canvas) {
        val scale=min(width/164f,height/68f)
        if(scale<=0)return
        val save=c.save()
        c.translate((width-164*scale)*.5f,(height-68*scale)*.5f)
        c.scale(scale,scale)
        fun box(x:Int,y:Int,w:Int,h:Int,tint:Int) {
            ink.color=tint or 0xff000000.toInt()
            c.drawRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),ink)
        }
        val deep=0x171630
        val rim=0x8c6278
        val glow=0xffd480
        val warm=0xed9354
        val jade=0x80ebd8
        val blue=0x354775
        box(1,3,162,62,deep)
        box(3,1,158,66,deep)
        for(i in 0..6)box(3,3+i*7,158,7,0x202045+i*0x08060a)
        for(i in 0..29) {
            val x=5+i*107%153
            val y=5+i*61%24
            box(x,y,1,1,if(i%3==0)glow else 0x9d9bc8)
        }
        box(21,9,9,6,glow);box(23,7,5,10,glow)
        box(24,7,6,6,0x28264f)
        for(i in 0..38) {
            val x=4+i*4
            val high=9+(i*129%13)
            box(x,49-high,4,high,0x323260)
            box(x+1,46-high,2,5,0x323260)
        }
        for(x in intArrayOf(10,18,29,133,143,153)) {
            val top=17+(x*33%15)
            box(x-1,top,2,52-top,deep)
            for(i in 0..4)box(x-2-i,top+2+i*3,4+i*2,4,deep)
        }
        box(3,49,158,16,0x291e38);box(3,49,158,2,0x795274)
        for(i in 0..12)box(6+i*12,51+(i*5)%12,4,1,0x513859)

        // Gable, chimney, hearth glow and open side entrances.
        box(100,6,6,13,deep);box(99,5,8,3,rim)
        box(102,3,3,1,0x9984a9);box(105,2,5,1,0x726489)
        for(i in 0..11) {
            box(79-i*4,4+i,6+i*8,1,0x5a3756)
            box(79-i*4,4+i,5,1,glow);box(80+i*4,4+i,5,1,0xdc7960)
        }
        box(37,15,90,3,deep);box(40,15,84,1,warm)
        box(45,18,74,42,deep)
        for(i in 0..2) {
            val x=47+i*24
            for(j in 0..1) {
                val y=28+j*11
                box(x,y,22,10,if(plan.complete)0x804956 else 0x374264)
                for(k in 0..2)box(x+1,y+1+k*3,20,1,if(plan.complete)rim else 0x526389)
                box(x+1,y+1,1,1,glow);box(x+20,y+8,1,1,glow)
            }
            if(i!=1) {
                box(x+4,30,14,12,deep);box(x+5,31,12,10,warm)
                box(x+5,36,12,5,glow);box(x+10,31,2,10,0x74405a)
                box(x+5,35,12,1,0x74405a);box(x+3,42,16,1,glow)
            } else {
                box(x+3,31,16,18,deep);box(x+5,33,12,16,0x432b46)
                box(x+11,31,1,4,glow);box(x+9,35,5,4,warm);box(x+10,36,3,2,glow)
                box(x+7,46,9,3,0xb36048);box(x+10,43,3,5,glow)
            }
        }
        for(i in 0..5) {
            val x=47+(i%3)*24
            val y=if(i<3)19 else 50
            if(slots==null) {
                box(x,y,22,8,if(plan.complete)0x975b59 else blue)
                box(x,y,22,2,if(plan.complete)0xf5ab6a else 0x8d95ba)
                box(x+4,y+4,6,1,rim)
                continue
            }
            val bit=1 shl i
            val held=slots and bit!=0
            val will=(after ?: slots) and bit!=0
            val tint=when { held && !will -> 0xff898a; !held && will -> jade; held -> glow; else -> blue }
            box(x,y,22,8,tint)
            box(x+1,y+1,20,6,if(held && will)0x985849 else 0x282339)
            if(held!=will) {
                box(x+8,y+3,7,2,tint)
                if(will)box(x+10,y+1,3,6,tint)
            } else if(held) {
                box(x+3,y+2,12,1,warm);box(x+17,y+4,2,2,glow)
            }
        }
        c.restoreToCount(save)
    }
}
