// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object WindrunnerChecks {
    fun verify() {
        val p=HeroPivot()
        for(d in intArrayOf(-1,1)) {
            p.clear()
            for(i in 0..14) {
                repeat(2) {
                    p.observe(i.toLong(),d*.11*i,1.278,true,true)
                    check(p.sprinting==(i>=9))
                }
            }
            p.observe(15,d*1.43,1.278,true,true)
            check(!p.sprinting)
            for(i in 16..24)p.observe(i.toLong(),d*.11*(28-i),1.278,true,true)
            check(p.sprinting)
            p.observe(25,d*.412,1.278,true,true)
            check(!p.sprinting)
            for(i in 26..40)p.observe(i.toLong(),d*.11*i,1.278,true,true)
            check(p.sprinting)
            p.observe(42,d*.11*42,1.278,true,true)
            check(!p.sprinting)
            p.observe(43,Double.NaN,1.278,true,true)
            check(!p.sprinting)
        }
        for(end in 0..3) {
            p.clear()
            for(i in 0..12)p.observe(i.toLong(),i*.1,1.278,true,true)
            check(p.sprinting)
            p.observe(13,if(end==3)1.2 else 1.3,if(end==0)2.278 else 1.278,end!=1,end!=2)
            check(!p.sprinting)
        }
        val r=IntArray(28).also { it[7]=70 }
        val kit=RootsPanel(0,r,IntArray(0),IntArray(0),worn=1)
        val block=RootsPanel(0,r,IntArray(0),IntArray(0),worn=1,guarding=1)
        val b=LumenQuadBatch(Windrunner.LIMIT+1)
        val small=LumenQuadBatch(Windrunner.LIMIT)
        for(body in TrailPose.entries) {
            val run=Windrunner.layer(body,kit,true)
            check(Windrunner.layer(body,kit,false)==body && Windrunner.layer(body,block,true)==body)
            if(body.slot !in 30..41) {
                check(run==body)
                continue
            }
            check(run.windStep==body.slot-30)
            val back=Arcfall.stride(run,-.11,false)
            check(back.windrun && back.suspension==run.suspension && Arcfall.stride(back,-.11,false)==run)
            val flecks=run.windStep%6>=3
            for(id in 0..5) {
                val land=IntArray(6){id}
                fun show(buf:LumenQuadBatch,left:Boolean) {
                    buf.clear()
                    Windrunner.kick(buf,run,left,100f,200f,32f,-5.5,1.278,land,-7,1,3)
                    check(buf.dropped==0)
                }
                show(small,false)
                check(small.count==0)
                show(b,false)
                if(id==0 || !flecks) {
                    check(b.count==0)
                    continue
                }
                check(b.count==Windrunner.LIMIT)
                val before=b.floats.copyOf()
                show(b,true)
                check(b.count==Windrunner.LIMIT)
                for(i in 0 until b.count) {
                    val o=i*16
                    check(kotlin.math.abs(before[o]+b.floats[o+2]-200f)<.001f)
                    check(before[o+1]==b.floats[o+1] && b.floats[o+3]<=222f)
                }
            }
        }
    }
}
