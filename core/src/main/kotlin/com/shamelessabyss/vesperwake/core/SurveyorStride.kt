package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

/** Draw-only fixed-tick cadence from measured horizontal displacement and known ground contact. */
class SurveyorStride {
    enum class Pose(val swing:Float,val tuck:Float) {
        NEUTRAL(0f,0f), STEP_A(1f,0f), STRIDE_MID(0f,0f), STEP_B(-1f,0f),
        STRIDE_RETURN(0f,0f), AIRBORNE(0f,1f)
    }
    private var owner:Sandbox?=null
    private var tick=-1L
    private var x=0.0
    private var legDistance=0.0
    /** Normalized progress of the measured gait. No input or physics state. */
    val phase:Double get()=legDistance/CYCLE
    private var idleTicks=0
    private var wasGrounded=false
    private var pose=Pose.NEUTRAL

    fun clear():Pose {
        owner=null
        tick=-1L
        x=0.0
        legDistance=0.0
        idleTicks=0
        wasGrounded=false
        pose=Pose.NEUTRAL
        return pose
    }

    /** Worker only, after physics. A repeated sample never advances a step or settle. */
    fun observe(world:Sandbox,reducedMotion:Boolean):Pose {
        if(reducedMotion) return clear()
        val current=world.clockTicks
        if(world===owner && current==tick) return pose
        val consecutive=world===owner && tick>=0L && current>tick && current-tick==1L
        val traveled=if(consecutive) abs(world.x-x) else 0.0
        val grounded=world.groundedLastTick
        pose=when {
            !consecutive -> { legDistance=0.0; idleTicks=0; Pose.NEUTRAL }
            !grounded -> { legDistance=0.0; idleTicks=0; Pose.AIRBORNE }
            !wasGrounded -> { legDistance=0.0; idleTicks=0; Pose.NEUTRAL }
            traveled>1e-9 -> {
                idleTicks=0
                legDistance=(legDistance+traveled)%CYCLE
                when {
                    legDistance<CYCLE*.25 -> Pose.STEP_A
                    legDistance<CYCLE*.50 -> Pose.STRIDE_MID
                    legDistance<CYCLE*.75 -> Pose.STEP_B
                    else -> Pose.STRIDE_RETURN
                }
            }
            else -> {
                if(idleTicks<SETTLE) idleTicks++
                if(idleTicks>=SETTLE) {
                    legDistance=0.0
                    Pose.NEUTRAL
                } else pose
            }
        }
        owner=world
        tick=current
        x=world.x
        wasGrounded=grounded
        return pose
    }

    companion object {
        const val CYCLE=1.32
        internal const val SETTLE=3
    }
}
