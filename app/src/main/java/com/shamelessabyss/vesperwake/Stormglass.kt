// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Rust owns both the interruption and the current waterline. Paint
 * the confirmed path only while the live wet cells still connect. */
internal class Stormglass private constructor(
    val x:Int,val row:Int,val side:Int,val targetX64:Int,val targetY64:Int,
    val rest:Int,private val levels:IntArray
) {
    companion object {
        const val LIMIT=40
        fun read(p:IntArray):Stormglass? {
            if(p.size!=28 || p[13]!=0x53544731 || p[14] !in -65536..65535 ||
                p[15] !in -4096..4095 || p[16]!=1 && p[16]!= -1 ||
                p[17] !in -65536..65535 || p[20] !in 1..12)return null
            val n=(p[17]-p[14])*p[16]+1
            if(n !in 2..7 || p[18] !in p[17]*64..p[17]*64+64 ||
                p[19] !in p[15]*64..p[15]*64+63)return null
            for(i in 0..6)if(if(i<n)p[21+i] !in 250..1000 else p[21+i]!=0)return null
            return Stormglass(p[14],p[15],p[16],p[18],p[19],p[20],p.copyOfRange(21,21+n))
        }
    }

    // Duplicate frames, pausing on the crest and returning from an overlay
    // must not ring a second time. Rest is the impact's real Rust lifetime.
    class Cue {
        private var world=0L
        private var impact=Long.MIN_VALUE
        fun hear(sid:Long,tick:Long,arc:Stormglass?,live:Boolean):Boolean {
            if(sid<=0 || tick<0 || arc==null)return false
            val start=tick-(12-arc.rest)
            if(sid==world && start==impact)return false
            world=sid
            impact=start
            return live && arc.rest>=8
        }
    }

    val span get()=levels.size

    /** Five marks per wet column including a vertical join. The fork closes
     * over the original warning. Keep the receipt still on reduced motion. */
    fun draw(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,animate:Boolean) {
        if(!b.canFitScene(5*span+5) || !mx.isFinite() || !my.isFinite() ||
            mx<=0 || my<=0 || !cx.isFinite() || !cy.isFinite() || u !in 1f..2048f)return
        val px=mx+((x+.5-cx)*u).toFloat()
        val py=my+((row+1.0-cy)*u).toFloat()
        val target=mx+((targetX64/64.0-cx)*u).toFloat()
        val eye=my+((targetY64/64.0-cy)*u).toFloat()
        if(!px.isFinite() || !py.isFinite() || !target.isFinite() ||
            min(px,target)>2*mx+u || max(px,target)< -u || py< -u || py>2*my+2*u)return
        val q=u/32f
        val beat=if(animate)12-rest else 3
        val lead=(beat*span/7).coerceAtMost(span-1)
        val light=if(animate)min(252,rest*62) else 214
        val spark=(light shl 24) or 0xffefac
        val ice=(light shl 24) or 0x99fafa
        val shadow=((light*3/4) shl 24) or 0x362653
        val bloom=((light/2) shl 24) or 0x1ebdcc
        var last=py
        for(i in levels.indices) {
            val mid=px+i*side*u
            val start=if(i==0)mid else mid-side*u*.5f
            val end=if(i==span-1)target else mid+side*u*.5f
            val z=py-u*(levels[i]/1000f)
            val a=min(start,end)
            val d=max(start,end)
            val rim=if(i==lead || !animate)spark else ice
            if(i>0)b.rect(start-q,min(last,z)-q,start+q,max(last,z)+q,rim)
            if(d>a) {
                b.gradient(a,z+q,d,z+min(9*q,py-z),bloom,0x001ebdcc)
                b.rect(a,z-q,d,z+2*q,shadow)
                b.rect(a,z-q,d,z+q,rim)
                val crest=(a+d)*.5f
                val h=if(animate)max(1,6-abs(i-lead)*3) else 2
                b.rect(crest-1.5f*q,z-q*h,crest+1.5f*q,z+q,rim)
            }
            last=z
        }
        // A split lightning barb sinks into the bank at the shooter's feet.
        val low=eye+9*q
        b.rect(target-q,min(last,low)-q,target+q,max(last,low)+q,spark)
        val lift=if(animate)min(4,beat) else 3
        for(dir in -1..1 step 2) {
            val a=target+dir*2.5f*q
            b.rect(a-1.5f*q,low-3*q,a+1.5f*q,low+q,ice)
            val d=target+dir*(5+lift)*q
            b.rect(d-q,low-(4+lift)*q,d+q,low-2*q,spark)
        }
    }
}
