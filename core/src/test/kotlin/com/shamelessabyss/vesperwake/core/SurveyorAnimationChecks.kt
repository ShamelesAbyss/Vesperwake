package com.shamelessabyss.vesperwake.core

object SurveyorAnimationChecks {
    fun run() {
        SurveyorGearMotionChecks.run()
        val extremes=longArrayOf(Long.MIN_VALUE,Long.MIN_VALUE+1,-25,-12,-6,-3,-1,0,1,3,6,12,25,
            Long.MAX_VALUE-1,Long.MAX_VALUE)
        for(moving in listOf(false,true)) for(airborne in listOf(false,true)) for(mining in listOf(false,true)) {
            val pose=when {
                mining->SurveyorPose.MINE
                airborne->SurveyorPose.AIR
                moving->SurveyorPose.WALK
                else->SurveyorPose.IDLE
            }
            val first=when(pose) {
                SurveyorPose.IDLE->0; SurveyorPose.WALK->4
                SurveyorPose.AIR->12; SurveyorPose.MINE->14
                else->error("Legacy pose expected")
            }
            val count=when(pose) {
                SurveyorPose.IDLE,SurveyorPose.MINE->4
                SurveyorPose.WALK->8; SurveyorPose.AIR->2
                else->error("Legacy pose expected")
            }
            fun checkTick(tick:Long) {
                val animated=SurveyorAnimation.frame(tick,moving,airborne,mining,true)
                val still=SurveyorAnimation.frame(tick,moving,airborne,mining,false)
                check(animated==PrismaAtlas.animationFrame(pose,tick))
                val duration=when(pose) { SurveyorPose.IDLE->12L; SurveyorPose.AIR->6L; else->3L }
                check(animated==first+Math.floorMod(Math.floorDiv(tick,duration),count.toLong()).toInt())
                check(animated in first until first+count)
                check(still==first)
                check(PrismaAtlas.surveyor(still).asset==PrismaAtlas.SURVEYOR_ASSET)
                // A stopped context must not retain the last animated frame.
                check(SurveyorAnimation.frame(tick,moving,airborne,mining,false)==still)
                check(SurveyorAnimation.frame(tick,moving,airborne,mining,true)==animated)
            }
            extremes.forEach(::checkTick)
            for(tick in -512L..512L) checkTick(tick)
        }
        // Each pose remains recognizable without cosmetic motion, and re-entry has
        // no accumulated phase: animation resumes at the actual simulation tick.
        check(SurveyorAnimation.frame(17,false,false,false,false)==0)
        check(SurveyorAnimation.frame(17,true,false,false,false)==4)
        check(SurveyorAnimation.frame(17,true,true,false,false)==12)
        check(SurveyorAnimation.frame(17,true,true,true,false)==14)
        val world=Sandbox.begin(6)
        repeat(128) {
            val before=world.x
            world.tick(Input(move=if(it<48) 1 else 0,jump=it==28))
            val saved=world.encode()
            val moving=world.x!=before
            SurveyorAnimation.frame(world.clockTicks,moving,!world.isGrounded,false,false)
            SurveyorAnimation.frame(world.clockTicks,moving,!world.isGrounded,false,true)
            check(world.encode().contentEquals(saved))
        }
        println("SURVEYOR_ANIMATION_PASS: all pose combinations, static admitted-state poses, exact legacy cadence, signed tick extremes, no saved-world mutation")
    }
}
