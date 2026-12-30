// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object WindrunnerChecks {
    private fun checkContacts() {
        val b=LumenQuadBatch(Windrunner.LIMIT+1)
        val land=IntArray(12){1}
        val small=LumenQuadBatch(6,2)
        // Replay 16 presentation samples per cel at an integer world
        // boundary. A contact cannot slide along the block with the camera.
        for(left in listOf(false,true))for(start in listOf(TrailPose.STEP_0,TrailPose.RUN_0,TrailPose.WINDRUN_0)) {
            val d=if(left)-1 else 1
            for(half in 0..1)for(origin in listOf(-4.0,-4.5)) {
                var anchor=Double.NaN
                var launch=Double.NaN
                for(i in 0 until 6*16) {
                    val step=i/16
                    val fraction=(i%16+.5)/16
                    val pose=TrailPose.entries[start.ordinal+6*half+step]
                    val dx=d*0.11
                    val x=origin+dx*(step+fraction)
                    val phase=(6*half+step+1)%12/12.0
                    val lift=pose.windrun && step>=3
                    fun draw(target:LumenQuadBatch,rain:Boolean,y:Double=1.278) {
                        target.clear()
                        Windrunner.tread(target,pose,left,100f,200f,32f,x,y,land,-6,1,4,
                            dx,phase,fraction,rain)
                        check(target.dropped==0 && target.criticalDrops==0)
                    }
                    draw(small,true)
                    check(small.count==0)
                    draw(b,false)
                    if(pose==TrailPose.RUN_5 || pose==TrailPose.RUN_11) {
                        check(b.count==0)
                        continue
                    }
                    check(b.count==if(lift)6 else 2)
                    val center=(b.floats[0]+b.floats[2])/2
                    val world=x*32+center-100
                    if(lift) {
                        // Remove the ballistic offset of the first seed.
                        val startX=world+d*(2+2*(step-3+fraction))
                        if(launch.isNaN())launch=startX
                        check(kotlin.math.abs(startX-launch)<.001)
                    } else {
                        if(anchor.isNaN())anchor=world
                        check(kotlin.math.abs(anchor-world)<.001 && b.floats[1]==222f)
                    }
                    draw(b,true)
                    if(lift)check(b.count==6)
                    else {
                        val distance=3+1.35*(step+fraction)
                        val sole=if(pose.windrun)22 else 25
                        val root=origin*32+d*(sole-15.5+1.76)
                        val edge=kotlin.math.floor(root/32)*32
                        val sides=(if(root-edge>=distance)1 else 0)+(if(edge+32-root>=distance)1 else 0)
                        check(b.count==2+sides)
                        for(j in 0 until b.count) {
                            val px=x*32-100
                            check(px+b.floats[j*16]>=edge-.001 && px+b.floats[j*16+2]<=edge+32.001)
                        }
                    }
                    for(j in 0 until b.count) {
                        val o=j*16
                        check(b.floats[o+2]>b.floats[o] && b.floats[o+3]>b.floats[o+1])
                        if(lift)check(b.floats[o+3]<=222f)
                    }
                    draw(b,true,1.1)
                    check(b.count==0)
                    land.fill(0)
                    draw(b,true)
                    check(b.count==0)
                    land.fill(1)
                }
            }
        }
    }

    fun verify() {
        checkContacts()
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
