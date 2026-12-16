package com.shamelessabyss.vesperwake.core

fun checkRecovery() {
    fun source(s:Long)=Sandbox(s).apply { repeat(60) { tick() } }.encode()
    val a=source(200)
    val b=source(-5)
    val corrupt=a.clone().apply { this[20]=(this[20].toInt() xor 1).toByte() }
    val absent=SaveCandidate(false,null)
    val good=SaveCandidate(true,a)
    val backup=SaveCandidate(true,b)
    val broken=SaveCandidate(true,corrupt)
    val orig=corrupt.clone(); val prior=b.clone(); val keep=a.clone()
    val fresh=SaveRecovery.choose(11,absent,absent,false)
    check(fresh.world.seed==11L && fresh.mode.canWrite)
    val normal=SaveRecovery.choose(11,good,absent,true)
    check(normal.world.seed==200L && normal.mode.canWrite)
    val conflict=SaveRecovery.choose(11,good,broken,false)
    check(conflict.world.seed==200L && conflict.mode==SaveMode.CONFLICT && !conflict.mode.canWrite)
    val fallback=SaveRecovery.choose(11,broken,backup,false)
    check(fallback.world.seed==-5L && !fallback.mode.canWrite && fallback.mode==SaveMode.BACKUP)
    val brokenBoth=SaveRecovery.choose(11,broken,broken,false)
    check(brokenBoth.mode==SaveMode.DAMAGED && !brokenBoth.mode.canWrite)
    val inFlight=SaveRecovery.choose(11,absent,absent,true)
    check(inFlight.mode==SaveMode.INTERRUPTED && !inFlight.mode.canWrite)
    val oversize=SaveRecovery.choose(11,SaveCandidate(true,ByteArray(Sandbox.MAX_SAVE_LENGTH+1)),absent,false)
    check(oversize.mode==SaveMode.DAMAGED)
    check(orig.contentEquals(corrupt) && keep.contentEquals(a) && prior.contentEquals(b))
    println("Save recovery: valid primary, corrupt backup, valid backup, both corrupt, .new-only and immutable evidence passed")
}
