// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.SurveyorFlight.Pose

internal object ArcfallChecks {
    fun verify() {
        fun page(onMount:Boolean=false,hook:Boolean=false,guard:Int=0,life:Int=70,low:Boolean=false)=
            RootsPanel(0,IntArray(28).apply { this[7]=life },IntArray(0),IntArray(0),
                worn=1,riding=onMount,hooked=hook,guarding=guard,crouched=low)

        // The Android 15 guest presented falling at 396, then grounded
        // at 405. Keep the real six-tick landing and cover that gap.
        val motion=HeroMotion()
        val witness=motion.landing
        fun fall(slot:Int=90,live:Boolean=true) {
            witness.clear()
            witness.observe(395,Pose.FALL,0,false)
            witness.observe(396,Pose.FALL,0,false)
            motion.record(1,1,1,396,slot,22,false,live,true)
            repeat(6) {
                witness.observe(397L+it,Pose.LAND,it,true)
                check(!witness.missed(397L+it))
            }
        }
        fun hold(end:Int=405) {
            for(tick in 403L..end.toLong())witness.observe(tick,Pose.NONE,0,true)
        }
        fall()
        hold()
        check(witness.missed(405))
        motion.record(1,1,2,405,93,22,false,true,true)
        check(!witness.missed(405))
        for(slot in listOf(87,91,92,93,12,-2)) {
            fall(slot)
            hold()
            check(!witness.missed(405))
        }
        fall(live=false)
        hold()
        check(!witness.missed(405))
        fall()
        hold(409)
        check(!witness.missed(409))
        fall()
        witness.observe(405,Pose.NONE,0,true)
        check(!witness.missed(405))
        for(pose in listOf(Pose.RISE,Pose.AIR,Pose.FALL,Pose.NONE)) {
            fall()
            witness.observe(403,pose,0,false)
            witness.observe(404,Pose.NONE,0,true)
            check(!witness.missed(404))
        }
        fall()
        witness.clear()
        witness.observe(396,Pose.FALL,0,false)
        repeat(6) { witness.observe(397L+it,Pose.LAND,it,true) }
        hold()
        check(!witness.missed(405))
        fall()
        motion.record(1,1,2,400,93,22,false,true,true)
        hold()
        check(!witness.missed(405))
        val hero=page()
        val grove=RootsPanel(1,IntArray(28),IntArray(0),IntArray(0))
        check(grove.groveHands(false,false))
        check(!grove.groveHands(true,false) && !grove.groveHands(false,true))
        check(!hero.groveHands(false,false))
        for(body in TrailPose.entries) {
            check(Arcfall.stride(body,.1,false)==body && Arcfall.stride(body,-.1,true)==body)
            check(Arcfall.stride(body,.1,null)==body)
            val back=Arcfall.stride(body,.1,true)
            check(Arcfall.stride(body,-.1,false)==back)
            check(Arcfall.stride(back,.1,true)==body)
            check(back.suspension==body.suspension)
            if(!body.gait)check(back==body)
        }
        check(Arcfall.stride(TrailPose.RUN_0,.1,true)==TrailPose.RUN_4)
        check(Arcfall.stride(TrailPose.STEP_11,.1,true)==TrailPose.STEP_5)
        fun sample(phase:Pose,dy:Double,age:Int=0,base:TrailPose=TrailPose.NORMAL,
                   kit:RootsPanel?=hero,enabled:Boolean=true)=Arcfall.layer(base,kit,phase,age,dy,enabled)
        check(sample(Pose.RISE,-.282)==TrailPose.AIR_LAUNCH)
        check(sample(Pose.RISE,-.188)==TrailPose.AIR_RISE)
        check(sample(Pose.RISE,-.09)==TrailPose.AIR_TUCK)
        check(sample(Pose.RISE,-.01)==TrailPose.AIR_APEX)
        check(sample(Pose.FALL,.005)==TrailPose.AIR_APEX)
        check(sample(Pose.FALL,.109)==TrailPose.AIR_TIP)
        check(sample(Pose.FALL,.198)==TrailPose.AIR_FALL)
        check(sample(Pose.FALL,.42)==TrailPose.AIR_REACH)
        val land=listOf(TrailPose.LAND_TOUCH,TrailPose.LAND_SINK,TrailPose.LAND_SINK,
            TrailPose.LAND_RISE,TrailPose.LAND_RISE,TrailPose.LAND_RISE)
        land.forEachIndexed { i,p -> check(sample(Pose.LAND,if(i==0).07 else 0.0,i)==p) }
        DownstepChecks.verify()
        sunshot()
        archery()
        for(age in listOf(-1,6,20))check(sample(Pose.LAND,0.0,age)==TrailPose.NORMAL)
        for(pose in TrailPose.entries) if(pose!=TrailPose.NORMAL)
            check(sample(Pose.FALL,.22,base=pose)==pose)
        for(kit in listOf(null,page(onMount=true),page(hook=true),page(guard=8),page(life=0),page(low=true)))
            check(sample(Pose.RISE,-.28,kit=kit)==TrailPose.NORMAL)
        for(dy in listOf(-20.0,-.08,0.0,Double.NaN,Double.POSITIVE_INFINITY))
            check(sample(Pose.FALL,dy)==TrailPose.NORMAL)
        check(sample(Pose.RISE,-.282,enabled=false)==TrailPose.NORMAL)
        check(sample(Pose.LAND,-.282)==TrailPose.NORMAL)
        check(sample(Pose.AIR,0.0)==TrailPose.NORMAL)
    }

    private fun sunshot() {
        val press=StrikePress()
        check(!press.freshDirection())
        press.steered=true
        check(press.freshDirection())
        press.accepted()
        check(press.allows(false,true) && !press.freshDirection())
        val stale=StrikeWindow(6,2,1,0,0)
        check(!stale.currentDirection(9) && stale.currentDirection(8))
        check(!StrikeWindow(7,2,1,0,2).currentDirection(7))
        for(id in listOf(2,23,26,1)) for(dx in listOf(-21,-20,0,20,21)) for(dy in listOf(-100,94,95,100)) {
            val worn=(1 shl (id-1)) or 4
            val aimed=Sunshot.primary(dx,dy,true,false,true,worn)
            check((aimed==Sunshot.VERB)==(id in listOf(2,23) && dy>=95 && dx in -20..20))
            check(Sunshot.primary(dx,dy,false,false,true,worn)==258)
            check(Sunshot.primary(dx,dy,true,true,true,worn)==258)
            check(Sunshot.primary(dx,dy,true,false,false,worn)==258)
            check(Sunshot.primary(dx,dy,true,false,true,worn and 4.inv())==258)
        }
        val mark=Sunshot(28.5,49.9,160)
        for(room in listOf(13,14)) {
            val b=LumenQuadBatch(room+32,32)
            for(tick in 159L..171L) {
                b.clear()
                mark.draw(b,64f,64f,28.5,49.9,32f,tick)
                check(b.count==(if(room==14 && tick in 160L..170L)14 else 0))
                check(b.dropped==0)
            }
        }
    }

    // The weapon at the end of the composed stream must be the complete
    // released cel at this body's glove, including the last arrow's inlay.
    private fun archery() {
        val batch=LumenQuadBatch(128,48)
        val reference=LumenQuadBatch(64)
        for(id in listOf(2,23,26)) {
            val mask=1 shl (id-1)
            val duration=if(id==26)18 else 11
            val gear=RootsPanel(0,IntArray(28).apply { this[7]=70 },IntArray(0),IntArray(0),
                worn=mask or (1 shl 6) or (1 shl 21) or (1 shl 8) or (1 shl 9))
            for(left in listOf(true,false)) for(tilt in -1..1) {
                val shot=checkNotNull(Fletching.accepted(2,10,mask or 8,
                    ((if(left)-70 else 70) shl 16) or (tilt*80 and 65535)))
                for(body in TrailPose.entries) if(body.gait || body.arcfall) {
                    val age=(body.slot+tilt)%duration
                    val release=checkNotNull(shot.pose(2,10L+age,gear.worn,duration-age))
                    batch.clear()
                    reference.clear()
                    batch.surveyor(22,16f,24f,32f,left,body)
                    check(gear.outfit(batch,16f,24f,32f,left,22,false,pose=body,shot=shot,release=release))
                    val grip=body.bowHandX(tilt)
                    if(tilt>0)check(grip==body.handX)
                    check(grip in body.handX..body.handX+7)
                    check(FletchingArt.draw(reference,if(left)4.5f-grip else 27.5f+grip,
                        24.5f+body.handY,32f,left,release.recoil,id,4,tilt))
                    check(batch.dropped==0 && batch.count>reference.count)
                    val offset=(batch.count-reference.count)*16
                    for(i in 0 until reference.count*16)check(batch.floats[i+offset]==reference.floats[i])
                }
            }
        }
    }
}
