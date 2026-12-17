package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

fun checkSurveyorStride() {
    val world=Sandbox.begin(6)
    val stride=SurveyorStride()
    val control=Sandbox.begin(6)
    fun advance(input:Input=Input()):SurveyorStride.Pose {
        world.tick(input)
        control.tick(input)
        val saved=world.encode()
        val pose=stride.observe(world,false)
        check(stride.observe(world,false)==pose && world.encode().contentEquals(saved))
        check(control.encode().contentEquals(saved))
        return pose
    }
    repeat(25){check(advance() in setOf(SurveyorStride.Pose.NEUTRAL,SurveyorStride.Pose.AIRBORNE))}
    check(world.groundedLastTick)
    check(advance(Input(move=1))==SurveyorStride.Pose.STEP_A)
    repeat(3){advance(Input(move=1))}
    check(advance()==SurveyorStride.Pose.STRIDE_MID)
    check(advance()==SurveyorStride.Pose.STRIDE_MID)
    check(advance()==SurveyorStride.Pose.NEUTRAL)
    check(advance(Input(jump=true,move=1))==SurveyorStride.Pose.AIRBORNE && !world.groundedLastTick)
    repeat(48){advance()}
    check(world.groundedLastTick && stride.observe(world,false)==SurveyorStride.Pose.NEUTRAL)
    check(advance(Input(move=1))==SurveyorStride.Pose.STEP_A)
    val paused=world.encode()
    check(stride.clear()==SurveyorStride.Pose.NEUTRAL && stride.observe(world,false)==SurveyorStride.Pose.NEUTRAL)
    check(stride.observe(world,true)==SurveyorStride.Pose.NEUTRAL && world.encode().contentEquals(paused))
    check(stride.observe(Sandbox.decode(paused),false)==SurveyorStride.Pose.NEUTRAL)
    world.tick(); control.tick()
    world.tick(); control.tick()
    check(stride.observe(world,false)==SurveyorStride.Pose.NEUTRAL)
    val seen=mutableSetOf<SurveyorStride.Pose>()
    var blocked=0
    repeat(480) {
        val x=world.x
        val pose=advance(Input(move=1))
        if(world.groundedLastTick && abs(world.x-x)<1e-9) {
            blocked++
            if(blocked>=SurveyorStride.SETTLE) check(pose==SurveyorStride.Pose.NEUTRAL)
        } else {
            blocked=0
            seen.add(pose)
        }
    }
    check(blocked>=SurveyorStride.SETTLE && seen.containsAll(listOf(SurveyorStride.Pose.STEP_A,
        SurveyorStride.Pose.STEP_B,SurveyorStride.Pose.STRIDE_MID,SurveyorStride.Pose.STRIDE_RETURN)))
    println("SURVEYOR_STRIDE_PASS: actual seed 6 world walk, jump, stop, blocked wall, reset and exact saves")
}
fun main()=checkSurveyorStride()
