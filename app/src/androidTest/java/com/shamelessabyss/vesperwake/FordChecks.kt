// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object FordChecks {
    fun verify() {
        val a=intArrayOf(0x464f5231,-133,0,1000,1000,0,1,0,1000,0,0,0,1).copyOf(28)
        check(Fordlight.read(IntArray(28))==null)
        for((i,v) in listOf(0 to 0,1 to Int.MIN_VALUE,2 to 4096,3 to 249,4 to -1,5 to 1001,
            6 to 0,7 to 1100,8 to -1,9 to 1100,10 to -1,11 to 1001,12 to 2))
            check(Fordlight.read(a.copyOf().also { it[i]=v })==null)
        val f=checkNotNull(Fordlight.read(a))
        val idle=f.layer(TrailPose.REST,-132.5,.277,true,0.0,0.0,.25,.5,0)
        check(idle==TrailPose.WATER_IDLE_0)
        check(f.layer(TrailPose.REST,-132.5,.277,true,0.0,0.0,.25,.5,48)==TrailPose.WATER_IDLE_1)
        val b=LumenQuadBatch(48,12)
        val small=LumenQuadBatch(18,12)
        val tiny=checkNotNull(Fordlight.read(a.copyOf().apply { this[12]=0 }))
        val rise=TrailPose.AIR_LAUNCH
        check(tiny.layer(rise,-132.5,.177,false,.04,-.08,.1,.3,1)==TrailPose.WATER_RISE)
        check(tiny.layer(rise,-132.5,.177,false,.04,.08,.1,.3,1)==TrailPose.WATER_FALL)
        check(f.layer(rise,-132.5,.177,false,.04,.08,.1,.3,1)==rise)
        check(f.layer(TrailPose.REST,-131.5,.277,true,0.0,0.0,0.0,1.0,4)==TrailPose.REST)
        for(side in listOf(false,true)) {
            val seen=mutableSetOf<Int>()
            for(i in 0..95) {
                val step=f.layer(TrailPose.STEP_0,-132.5,.277,true,
                    if(side)-.068 else .068,0.0,i/96.0,.5,i.toLong())
                seen.add(step.slot)
                b.clear()
                for(dst in listOf(b,small))
                    f.wake(dst,step,300f,300f,300f,300f,-132.5,.277,32f,side,i.toLong())
                check(small.count==0 && small.dropped==0 && b.count in 1..12 && b.dropped==0)
                for(j in 0 until b.count) {
                    val n=j*16
                    check(b.floats[n]>=284f && b.floats[n+2]<=348f)
                }
            }
            check(seen==(128..135).toSet())
        }
        for(p in TrailPose.entries.filter { it.combat || it.rope || it.working || it.landing })
            check(f.layer(p,-132.5,.277,true,.052,0.0,.15,.8,44)==p)
        println("FORD_HOST_PASS step=8 rest=2 air=2 mirrors=192")
    }
}
