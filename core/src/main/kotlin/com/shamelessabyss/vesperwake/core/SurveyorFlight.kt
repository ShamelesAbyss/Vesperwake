package com.shamelessabyss.vesperwake.core

/** Worker-owned, allocation-free observation of completed physics; never writes the world. */
class SurveyorFlight {
    enum class Pose { NONE, AIR, RISE, FALL, LAND }
    private var owner:Sandbox?=null
    private var tick=0L
    private var y=0.0
    private var grounded=false
    var pose=Pose.NONE; private set
    var landingAge=0; private set

    fun clear():Pose {
        owner=null
        tick=0L
        y=0.0
        grounded=false
        pose=Pose.NONE
        landingAge=0
        return pose
    }

    /** Repeated ticks are idempotent; discontinuities establish a baseline, not a landing. */
    fun observe(world:Sandbox):Pose {
        val now=world.clockTicks
        if(owner===world && now==tick) return pose
        val consecutive=owner===world && tick!=Long.MAX_VALUE && now==tick+1L
        val onGround=world.groundedLastTick
        val dy=if(consecutive) world.y-y else 0.0
        when {
            !consecutive -> { pose=if(onGround) Pose.NONE else Pose.AIR; landingAge=0 }
            !onGround && dy<0.0 -> { pose=Pose.RISE; landingAge=0 }
            // Collision substeps can briefly release contact while settling. Finish
            // this one-shot rather than restart it on that next contact edge.
            // Upward displacement cancels immediately; lost authoritative support
            // below must remain a genuine fall, not a retained landing pose.
            pose==Pose.LAND && landingAge<LAND_TICKS-1 && (onGround || world.isGrounded) -> landingAge++
            !onGround -> { pose=if(dy>0.0) Pose.FALL else Pose.AIR; landingAge=0 }
            !grounded -> { pose=Pose.LAND; landingAge=0 }
            else -> { pose=Pose.NONE; landingAge=0 }
        }
        owner=world
        tick=now
        y=world.y
        grounded=onGround
        return pose
    }

    companion object { const val LAND_TICKS=6 }
}
