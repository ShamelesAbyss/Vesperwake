package com.shamelessabyss.vesperwake.core

/** Presentation only: no world reads, wall clock, retained phase or simulation changes. */
object SurveyorAnimation {
    /** A stale frame may be drawn, but its transient recovery cannot cross contexts. */
    fun flightForContext(flight:SurveyorFlight.Pose,current:Boolean):SurveyorFlight.Pose =
        if(current) flight else SurveyorFlight.Pose.NONE

    /** Mining stays first. Missing flight observations retain the historical generic AIR. */
    fun frame(clockTicks:Long,moving:Boolean,airborne:Boolean,mining:Boolean,animate:Boolean,
        flight:SurveyorFlight.Pose=SurveyorFlight.Pose.NONE,landingAge:Int=0):Int {
        val pose=when {
            mining->SurveyorPose.MINE
            flight==SurveyorFlight.Pose.LAND->SurveyorPose.LAND
            airborne && flight==SurveyorFlight.Pose.RISE->SurveyorPose.RISE
            airborne && flight==SurveyorFlight.Pose.FALL->SurveyorPose.FALL
            airborne->SurveyorPose.AIR
            moving->SurveyorPose.WALK
            else->SurveyorPose.IDLE
        }
        // LAND is one-shot and age-driven, never a global clock loop. Reduced motion
        // uses the first frame of the actual pose, including every landing age.
        val ticks=if(!animate) 0L else if(pose==SurveyorPose.LAND) landingAge.toLong() else clockTicks
        return PrismaAtlas.animationFrame(pose,ticks)
    }
}
