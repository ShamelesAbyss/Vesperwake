// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A little sign on the ridge for a real, finished guild room. GAT1's
 * smallest neighborhood is 40 tiles plus the watch's ten-tile setback.
 * The outer bay is three tiles closer. Fade before the sector can rotate. */
internal object WatchSignal {
    private fun soften(x:Float):Float {
        val z=x.coerceIn(0f,1f)
        return z*z*(3f-2f*z)
    }

    // One twelve-stroke unit substitutes for an offscreen facade. Never
    // mint a second marker, discovery record, target or simulation clock.
    fun draw(b:LumenQuadBatch, room:Gatehouse, cx:Double, cy:Double, player:Double,
             mx:Float,my:Float,u:Float,day:Float,rain:Boolean,tick:Long,home:Int?) {
        if(room.service!=2 || room.fitted!=511 || room.faults!=0 || room.stage!=2 ||
            !b.artReady || !day.isFinite() || !player.isFinite() || u<8f ||
            home!=null && abs(home-room.center)<=2)return
        val dx=room.center+.5-cx
        val px=room.center+.5-player
        if((dx>0)!=(px>0))return
        val distance=max(abs(dx),abs(px)).toFloat()
        val close=min(abs(dx),abs(px)).toFloat()
        // The approach meets either the arch or the room first. At the
        // widest zoom, both fades must fit in as little as 2.8 tiles.
        val edge=mx/u+if(dx*room.hand>0)5.2f else 2f
        val span=45f-edge
        if(distance>=45f || close<=edge || abs(room.floor-cy)>24 || span<=0f)return
        val rise=soften((close-edge)/min(2.5f,span*.4f))
        val alpha=rise*soften((45f-distance)/min(8f,span*.6f))*soften((24f-abs(room.floor-cy).toFloat())/8f)
        // Keep apparent lateral speed low even on the narrowest approach.
        val retreat=((abs(dx).toFloat()-edge)/max(18f,span)).coerceIn(0f,1f)
        val strength=(alpha*(244-64*retreat)).toInt()
        // lumen_quad.frag discards coverage below .01.
        if(strength<3 || !b.canFitScene(GatehousePaint.KEEP+GatehousePaint.SIMPLE))return
        val point=mx*(.68f+.15f*retreat)
        val x=mx+if(dx>0)point else -point
        val unit=minOf(.122f*u,my/24f,mx/54f)*(1f-.42f*retreat)
        if(unit<.68f)return
        val y=my*(1.022f-.19f*retreat)+((room.floor-cy)*.085*u).toFloat().coerceIn(-my*.08f,my*.08f)
        val sun=day.coerceIn(0f,1f)*(if(rain).65f else 1f)
        val opacity=strength shl 24
        fun tone(dark:Long,bright:Long)=opacity or (ClassicVista.tint(dark,bright,sun) and 0xffffff)
        val night=tone(0x17152f,0x493957)
        val wall=tone(0x403058,0x925c62)
        val cap=when(room.kind){
            0->tone(0x393758,0x776276)
            1->tone(0x1e415d,0x428081)
            else->tone(0x542441,0xbc5c4b)
        }
        val gild=tone(0xf39e5d,0xffca7b)
        val lamp=tone(if((tick/21+room.watch) and 3L==1L)0xffcb70 else 0xffe9a6,0xffcf8a)
        fun cut(a:Int,h:Int,w:Int,t:Int,high:Int,low:Int=high){
            val l=if(room.hand==1)a else -a-w
            b.gradient(x+l*unit,y-(h+t)*unit,x+(l+w)*unit,y-h*unit,high,low)
        }
        // Stagger the buttress, doorway and mast into the haze. Even on a
        // narrow display 11 units fit below the ridge (unit <= my / 24).
        val haze=(night and 0xffffff) or 0x03000000
        cut(-6,-11,12,21,wall,haze)
        cut(-7,-6,2,16,night,haze)
        cut(-3,-4,4,12,night,haze)
        cut(2,4,2,3,lamp)
        cut(-7,10,14,2,cap,night)
        when(room.kind){
            0->for(n in 0..2)cut(-6+5*n,12,3,3,cap)
            1->{cut(-9,11,18,1,gild);cut(-5,12,10,2,cap);cut(-2,14,4,2,cap)}
            else->for(n in 0..2)cut(-6+4*n,12,4,2+2*n,cap)
        }
        cut(6,-7,1,23,night,haze)
        cut(6,15,5,1,gild)
        cut(8,11,3,4,night)
        cut(9,12,1,2,lamp)
    }
}
