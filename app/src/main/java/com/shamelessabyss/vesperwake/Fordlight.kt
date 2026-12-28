// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.SurveyorStride
import kotlin.math.abs
import kotlin.math.floor

/** FOR1 follows the same foot sample used by the Rust movement step.
 * This page belongs to one snapshot only. Never retain a shoreline or a
 * water height across a jump, a drain, an edit, or a session boundary. */
internal class Fordlight private constructor(
    private val col:Int,private val row:Int,private val foot:Int,private val chest:Int,
    private val head:Int,private val west:Int,private val east:Int,private val above:Int,
    private val highWest:Int,private val highEast:Int,private val contact:Boolean
) {
    companion object {
        const val PAGE=127
        fun read(a:IntArray):Fordlight? {
            if(a.size!=28 || a[0]!=0x464f5231 || a[1] !in -65536..65535 ||
                a[2] !in -4096..4095 || a[12] !in 0..1 || a[6]!=1 || a[3]<250)return null
            for(i in 3..11)if(a[i] !in 0..1000)return null
            return Fordlight(a[1],a[2],a[3],a[4],a[5],a[7],a[8],a[10],a[9],a[11],a[12]==1)
        }
    }

    fun layer(base:TrailPose,x:Double,y:Double,grounded:Boolean,dx:Double,dy:Double,
              phase:Double,alpha:Double,tick:Long):TrailPose {
        if(tick<0 || grounded!=contact || floor(x)!=col.toDouble() || floor(y+.65)!=row.toDouble() ||
            !dx.isFinite() || !dy.isFinite() || abs(dy)>.43 || abs(dx)>.15)return base
        if(!grounded) {
            if(!base.airborne || !base.arcfall || base.landing || dy==0.0)return base
            // Use the same tick displacement as Arcfall. The stroke opens
            // on ascent, folds at the apex and extends again on the dive.
            // A frame skip or a surface crossing cannot queue another stroke.
            if(head>=750 && chest>=750) {
                val speed=(abs(dy)*20.0+1e-8).toInt().coerceAtMost(5)
                val stroke=if(dy<0)5-speed else 6+speed
                return TrailPose.entries[TrailPose.SWIM_0.ordinal+stroke]
            }
            return if(dy<0)TrailPose.WATER_RISE else TrailPose.WATER_FALL
        }
        if(base.slot in 12..17 && abs(dx)<1e-9)
            return if(tick%96<48)TrailPose.WATER_IDLE_0 else TrailPose.WATER_IDLE_1
        if(!base.gait || !phase.isFinite() || !alpha.isFinite() || abs(dx)<1e-9)return base
        // The same measured gait phase drives both sides of the bank.
        // Crossing into water never resets the foot that is in front.
        val gait=phase-abs(dx)*(1.0-alpha.coerceIn(0.0,1.0))/SurveyorStride.CYCLE
        val beat=((gait-floor(gait))*8).toInt().coerceIn(0,7)
        return TrailPose.entries[TrailPose.WADE_0.ordinal+beat]
    }

    // Keep the moving water inside actual wet cells. Shallow ripples lie at
    // the meniscus. If a deeper pool covers the helmet, two bubbles follow
    // the visor instead. No independent clock or animation state.
    fun wake(b:LumenQuadBatch,pose:TrailPose,sx:Float,sy:Float,mx:Float,my:Float,
             cx:Double,cy:Double,u:Float,left:Boolean,tick:Long) {
        if((!pose.wading && !pose.slip) || tick<0 || u !in 1f..2048f || !b.canFitScene(12))return
        val q=u/32f
        val d=if(left)-1 else 1
        val t=(tick%96).toInt()
        if(head>=750 && chest>=750) {
            for(i in 0..1) {
                val age=(t+i*24)%48
                val x=sx+d*q*(8+age/12)
                val y=sy-q*(11+age/3)
                b.rect(x-q,y-q,x+q,y+q,((214-3*age) shl 24) or 0xa7f6fa)
                b.rect(x,y-q,x+q,y,((241-3*age) shl 24) or 0xedfff2)
            }
            return
        }
        val high=above>0 && foot==1000
        val level=if(high)above else foot
        val line=my+((row+(if(high)0.0 else 1.0)-level*.001-cy)*u).toFloat()
        if(line<sy-.75f*u || line>sy+.84f*u)return
        val l=if(high)highWest else west
        val r=if(high)highEast else east
        val min=mx+((col-cx)*u).toFloat()-(if(l>=level)u else 0f)
        val max=mx+((col+1-cx)*u).toFloat()+(if(r>=level)u else 0f)
        // The rear foot drives off the bed, then the leading heel
        // brakes. Follow the two contacts, clipped by the live water.
        val step=if(pose.slip)minOf(8,pose.slipStep) else pose.wadeStep
        val stride=step in 0..7
        val strike=stride && step%4==0
        val expand=if(stride)step%4*3 else abs(48-t)/8
        val offset=if(stride)d*(4-expand) else 0
        val x=sx+q*offset
        for(dir in -1..1 step 2) {
            val p=x+dir*q*(6+expand)
            val a=maxOf(min,p-4*q)
            val z=minOf(max,p+4*q)
            if(z<=a)continue
            b.rect(a,line,z,line+q,0xc740cce0.toInt())
            val gleam=maxOf(a,p-2*q)
            if(z>gleam)b.rect(gleam,line-q,z,line,0xdef1ffe0.toInt())
            if(strike || step==10 || step==11) {
                val height=if(strike)4 else 7
                for(i in 1..3) {
                    val px=p+dir*i*2*q
                    val py=line-(height+if(i==2)2 else 0)*q
                    if(px>=min && px+q<=max)b.rect(px,py,px+q,py+q*(if(i==2)2 else 1),0xe389f7ed.toInt())
                }
            }
        }
    }
}
