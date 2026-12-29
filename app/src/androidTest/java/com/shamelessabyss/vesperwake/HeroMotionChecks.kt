// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.SurveyorFlight
import kotlin.math.roundToInt

/** Feed completed displacement through the live pose and UV selection
 * paths. The signed touch run checks the device end of this contract. */
internal object HeroMotionChecks {
    fun verify() {
        val hero=RootsPanel(0,IntArray(28).apply { this[7]=70 },IntArray(0),IntArray(0))
        val batch=LumenQuadBatch(64,64)
        check(!HeroMotion.eligible(false,1) && !HeroMotion.eligible(true,-1))
        check(!HeroMotion.eligible(true,Long.MAX_VALUE) && HeroMotion.eligible(true,0))
        for(reduced in listOf(false,true)) {
            for(side in listOf(-1,1))for(running in listOf(false,true)) {
                val dx=side*if(running).11 else .055
                val seen=mutableSetOf<Pair<Int,Int>>()
                val report=HeroMotion()
                for(i in 0 until 24) {
                    val t=i+1L
                    val live=HeroMotion.eligible(true,t)
                    val stage=HeroStride.layer(TrailPose.NORMAL,hero,true,false,dx,
                        (i+.5)/(if(running)12 else 24),1.0,t,live,false,null)
                    val p=HeroMotion.essential(stage,reduced)
                    check(p.gait && p.slot in (if(running)30..41 else 18..29))
                    if(reduced)check(p.slot%3==0)
                    batch.clear()
                    batch.surveyor(0,16f,24f,32f,side<0,p)
                    val f=batch.floats
                    check(batch.count==1 && batch.dropped==0 && (f[4]>f[6])==(side<0))
                    val uv=(minOf(f[4],f[6])*TrailSheet.WIDTH).roundToInt() to
                        (f[5]*TrailSheet.HEIGHT).roundToInt()
                    check(uv==(TrailSheet.left(p) to TrailSheet.top(p)))
                    seen.add(uv)
                    report.record(1,1,t,t,p.slot,0,true,live,reduced)
                }
                check(seen.size==if(reduced)4 else 12)
                check("in 24 moving submissions" in report.reading())
                check("0 pose changes " !in report.reading())
                check(("Essential motion" in report.reading())==reduced)
                report.record(1,2,1,25,-2,-1,false,false,reduced)
                check("0 moving submissions" in report.reading() && "1 missing body" in report.reading())
                check("Last ground movement · none" in report.reading())
            }
            for(p in TrailPose.entries) {
                val body=HeroMotion.essential(p,reduced)
                if(!reduced || (p.slot !in 12..41 && p.slot !in 128..135 &&
                        !p.windrun && p!=TrailPose.WATER_IDLE_1))check(body==p)
                if(reduced && p.windrun)check(body.windrun && body.windStep==p.windStep/3*3)
                if(reduced && p.wadeStep in 0..7)check(body.wadeStep==p.wadeStep/2*2)
                if(reduced && p==TrailPose.WATER_IDLE_1)check(body==TrailPose.WATER_IDLE_0)
                if(reduced && p.slot in 12..17)check(body==TrailPose.REST)
            }
            for(mask in 0..15) {
                fun moving(live:Boolean)=HeroMotion.baseFrames(live,reduced,mask and 1!=0,mask and 2!=0,
                    mask and 4!=0,mask and 8!=0)
                check(!moving(false) && moving(true)==(!reduced || mask!=0))
            }
            // Real FOR1 contact, local bank, opposite facings, dry-to-wet seam.
            val ford=checkNotNull(Fordlight.read(IntArray(28).apply {
                this[0]=0x464f5231;this[3]=800;this[6]=1;this[12]=1
            }))
            for(direction in listOf(-1,1)) {
                val hooves=mutableSetOf<Int>()
                val boots=mutableSetOf<Int>()
                for(i in 0..23) {
                    val phase=i/24.0
                    val step=Bridle.frame(true,direction*.155,0.0,phase,1.0,i.toLong(),
                        SurveyorFlight.Pose.NONE,-1,true,reduced)
                    hooves.add(step)
                    val pose=Bridle.pose(step)
                    check(pose.rideStep==step)
                    if(reduced)check(BridleArt.seat(step) in 20..22)
                    val wet=ford.layer(TrailPose.RUN_0,.5,0.0,true,direction*.11,0.0,phase,1.0,i.toLong())
                    val boot=HeroMotion.essential(wet,reduced)
                    check(boot.wadeStep in 0..7)
                    boots.add(boot.wadeStep)
                }
                check(hooves.size==if(reduced)4 else 8)
                check(boots.size==hooves.size)
                for(age in 0..1)check(Bridle.frame(true,direction*.155,0.0,.5,1.0,40L,
                    SurveyorFlight.Pose.LAND,age,true,reduced)==15)
                for(i in 0..2)check(Bridle.frame(false,.0,(i-1)*.1,.5,1.0,40L,
                    SurveyorFlight.Pose.NONE,-1,true,reduced)==12+i)
                check(Bridle.frame(true,0.0,0.0,.5,1.0,80L,SurveyorFlight.Pose.NONE,-1,
                    true,reduced)==if(reduced)0 else 2)
                check(Bridle.frame(true,.15,.0,.5,1.0,40L,SurveyorFlight.Pose.NONE,-1,false,reduced)==0)
            }
            val phases=listOf(SurveyorFlight.Pose.RISE to -.28,SurveyorFlight.Pose.FALL to .28,
                SurveyorFlight.Pose.LAND to .0)
            val flight=phases.map { (part,dy) ->
                HeroMotion.essential(Arcfall.layer(TrailPose.NORMAL,hero,part,0,dy,true),reduced)
            }
            check(flight==listOf(TrailPose.AIR_LAUNCH,TrailPose.AIR_REACH,TrailPose.LAND_TOUCH))
        }
        println("HERO_MOTION_PASS full=12 reduced=4 walk run mirrored UV grip reset jump landing ford sprint stag")
    }
}
