package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.sqrt

/** Host invariants: a graphics pose does not own any simulation progress. */
fun checkTwoBonePose() {
    fun dist(x: Float, y: Float): Float = sqrt(x*x+y*y)
    fun close(a: Float, b: Float, epsilon: Float=.0002f) =
        check(abs(a-b)<epsilon) { "$a differs from $b" }

    val output = FloatArray(12) { 999f }
    val bend = TwoBonePose(.044f,.043f)
    bend.write(.1f,-.1f,.129f,-.05f,true,output,2)
    check(output.take(2).all { it==999f } && output.takeLast(2).all { it==999f })
    close(output[8],.129f); close(output[9],-.05f)
    fun checkBones(start: Int, p: FloatArray, near: Float=.044f, far: Float=.043f) {
        close(dist(p[start+2]-p[start],p[start+3]-p[start+1]),near)
        close(dist(p[start+6]-p[start+4],p[start+7]-p[start+5]),far)
        check(p[start+2]==p[start+4] && p[start+3]==p[start+5])
    }
    for (goal in listOf(0f, .065f, 1f)) {
        val left=FloatArray(8); val right=FloatArray(8)
        bend.write(0f,0f,0f,goal,true,left,0)
        bend.write(0f,0f,0f,goal,false,right,0)
        checkBones(0,left); checkBones(0,right)
        close(left[2],-right[2]); close(left[3],right[3])
        check(left[7] in 0f.. .087f && left.all(Float::isFinite))
    }
    val before=output.copyOf()
    check(runCatching { bend.write(Float.NaN,0f,0f,0f,true,output,0) }.isFailure)
    check(runCatching { bend.write(0f,0f,0f,0f,true,output,5) }.isFailure)
    check(output.contentEquals(before))

    val rig=GlassbackLimbPose()
    val lines=FloatArray(32)
    for (step in -1000..1000) {
        val gait=step*.001f
        val alpha=rig.write(gait,lines)
        if (step==0) check(alpha==0) else {
            check(alpha in 1..255 && lines.all(Float::isFinite))
            repeat(4) { leg ->
                checkBones(leg*8,lines)
                check(lines[leg*8+6] in -.325f.. .325f)
                check(lines[leg*8+7] in -.043f.. -.015f)
            }
            if (step==1000) {
                close(lines[7],-.042f); close(lines[15],-.017f)
                close(lines[23],-.017f); close(lines[31],-.042f)
            }
            if (step==-1000) {
                close(lines[7],-.017f); close(lines[15],-.042f)
                close(lines[23],-.042f); close(lines[31],-.017f)
            }
        }
    }
    val last=lines.copyOf()
    repeat(100) { check(rig.write(1f,lines)==255 && lines.contentEquals(last)) }
    for (rest in floatArrayOf(0f,-0f,Float.NaN,Float.NEGATIVE_INFINITY,Float.POSITIVE_INFINITY))
        check(rig.write(rest,lines)==0 && lines.contentEquals(last))
    println("EIDOLITH_ARTICULATION_PASS: 2000 gait samples; exact fixed lengths, paired floor support, deterministic repeat and rest parity")
}

fun main()=checkTwoBonePose()
