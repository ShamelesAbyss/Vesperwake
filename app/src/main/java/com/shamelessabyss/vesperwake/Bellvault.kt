// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Signed impact and exact remaining recovery come from one Rust strike.
 * Reading the hint neither spends the jump nor prolongs the opening. */
internal object Bellvault {
    const val LIMIT=18
    private fun signed(x:Int)=x in 1101..1120 || x in -1120..-1101
    fun reserved(p:IntArray)=p.size==28 && signed(p[25]) && p[26]==0 && p[27]==0

    fun active(kit:RootsPanel?):Int {
        if(kit==null || !kit.worn.hasKit(16) || kit.dead || kit.crouched || kit.hooked ||
            kit.riding || kit.guarding!=0 || kit.castWord!=0 || kit.castY!=0)return 0
        val mark=kit.castX
        return if(signed(mark))mark else 0
    }

    fun pose(mark:Int,recovery:Int,animate:Boolean):TrailPose? {
        if(recovery !in 1..20 || mark!=1100+recovery && mark!= -1100-recovery)return null
        val beat=when {
            !animate -> 2
            recovery>=18 -> 0
            recovery>=14 -> 1
            recovery>=8 -> 2
            recovery>=4 -> 3
            else -> 4
        }
        return TrailPose.entries[TrailPose.BELLVAULT_0.ordinal+beat]
    }

    // A pair of rising notches behind the trailing leg. Keep them off
    // the hero's visor and away from the side of the striking head.
    fun lift(b:LumenQuadBatch,pose:TrailPose,sx:Float,sy:Float,u:Float,left:Boolean,animate:Boolean) {
        if(!pose.bellvault || !b.canFitScene(LIMIT+1) || u !in 1f..2048f ||
            !sx.isFinite() || !sy.isFinite())return
        val beat=if(animate)pose.vaultStep else 2
        val s=u/32
        val d=if(left)-1 else 1
        val x=sx-d*20*s
        val y=sy+s*(12-4*beat)
        for(row in 0..1) {
            val base=y+row*6*s
            val shade=if(row==0)0xffffe7a1.toInt() else 0xff50dede.toInt()
            for(i in -2..2) {
                val edge=x+s*i*2
                val top=base+kotlin.math.abs(i)*s*1.5f
                b.rect(edge-s,top,edge+s,top+s*2,shade)
            }
        }
        if(!animate)return
        for(i in 0..3) {
            val spark=sx+d*s*(i*10-16+(i-2)*beat)
            val high=sy+s*(19-(3+(i and 1)*2)*beat-i)
            val tint=if(i<2)0x993ccaca.toInt() else 0x9bffa042.toInt()
            b.rect(spark-s,high,spark+s,high+s*(2+beat),tint)
            b.rect(spark-s,high-s,spark+s,high+s,0xfffff4c8.toInt())
        }
    }
}
