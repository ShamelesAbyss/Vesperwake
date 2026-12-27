// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint

/** Two 60-focus staff volleys. Field page 96 owns the amount and the
 * extra current. No local clock, predictive readiness or touch surface. */
internal class StarwellDial {
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply { style=Paint.Style.STROKE }
    var energy=-1
        private set
    var star=false
        private set
    val caption get()=when {
        energy<0 -> -1
        else -> energy/60 + if(star)3 else 0
    }
    val label get()=when(caption){
        0 -> "Attack · Staff recharging"
        1 -> "Attack · One staff charge"
        2 -> "Attack · Two staff charges"
        3 -> "Attack · Starwell recharging twice as fast"
        4 -> "Attack · Starwell · One staff charge"
        5 -> "Attack · Starwell · Two staff charges"
        else -> "Use · Attack"
    }

    fun update(road:WaterRoad?,armed:Boolean):Boolean {
        val state=road?.roots
        val word=state?.focusWord ?: 0
        val amount=word and 255
        val valid=armed && state!=null && !state.dead && state.worn.hasKit(28) &&
            road.expedition && amount<=120 && (word and 0x20ff.inv())==0x600
        val next=if(valid)amount else -1
        val lit=valid && word and 8192!=0
        if(next==energy && lit==star)return false
        energy=next
        star=lit
        return true
    }

    // Leave the outer rim for weapon recovery and the live aim needle.
    // A completed semicircle has a bright endpoint even without colour.
    fun draw(c:Canvas,x:Float,y:Float,unit:Float,alpha:Float) {
        if(energy<0 || unit<8f || alpha<=0f)return
        val radius=.340f*unit
        val opacity=(alpha.coerceAtMost(1f)*255f).toInt()
        for(i in 0..1){
            val from=-82f+180f*i
            val fill=(energy-60*i).coerceIn(0,60)
            pen.color=0xff171129.toInt()
            pen.alpha=opacity
            pen.strokeWidth=maxOf(2f,unit*.056f)
            c.drawArc(x-radius,y-radius,x+radius,y+radius,from,164f,false,pen)
            if(fill==0)continue
            pen.color=when {
                fill==60 && star -> 0xffffdc82.toInt()
                fill==60 -> 0xff88f6e6.toInt()
                star -> 0xfff1a7ff.toInt()
                else -> 0xffb8a5ff.toInt()
            }
            pen.alpha=opacity
            pen.strokeWidth=maxOf(1f,unit*.027f)
            c.drawArc(x-radius,y-radius,x+radius,y+radius,from,164f*fill/60,false,pen)
            if(fill==60) {
                pen.strokeWidth=maxOf(2f,unit*.05f)
                c.drawArc(x-radius,y-radius,x+radius,y+radius,from+152f,12f,false,pen)
            }
        }
    }
}
