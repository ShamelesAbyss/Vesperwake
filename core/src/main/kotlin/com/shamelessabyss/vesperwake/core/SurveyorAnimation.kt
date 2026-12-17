package com.shamelessabyss.vesperwake.core

/** Presentation only: no world reads, wall clock, retained phase or simulation changes. */
object SurveyorAnimation {
    /**
     * Preserve the original mining > air > walking > idle priority and tick cadence.
     * Without admission, use the first frame of the actual pose rather than cycling
     * or retaining a frame from an earlier lifecycle/menu/viewport context.
     */
    fun frame(clockTicks:Long,moving:Boolean,airborne:Boolean,mining:Boolean,animate:Boolean):Int {
        val pose=when {
            mining->SurveyorPose.MINE
            airborne->SurveyorPose.AIR
            moving->SurveyorPose.WALK
            else->SurveyorPose.IDLE
        }
        return PrismaAtlas.animationFrame(pose,if(animate) clockTicks else 0L)
    }
}
