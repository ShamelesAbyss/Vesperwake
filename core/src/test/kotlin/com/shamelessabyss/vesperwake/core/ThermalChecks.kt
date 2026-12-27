package com.shamelessabyss.vesperwake.core

fun checkVisualThermals() {
    val room=TerrainHeadroom()
    check(room.maySurvey(0))
    room.measured(1,6_250_000,120)
    check(room.maySurvey(2))
    var at=10L
    for(delay in listOf(50,100,200,400,800,800)) {
        room.measured(at,6_250_001,120)
        check(!room.maySurvey(at+delay-1))
        at+=delay
        check(room.maySurvey(at))
    }
    repeat(6) { room.measured(at++,12_500_000,60) }
    room.measured(at,-1,60)
    check(room.surveys==14L && room.overruns==7L)
    check(room.maySurvey(at+50))
    room.memoryPressure(at)
    room.memoryPressure(at+1_000)
    check(!room.maySurvey(at+30_999) && room.maySurvey(at+31_000))
    for((hz,grace) in listOf(0 to 100L,60 to 100L,90 to 67L,120 to 50L,240 to 50L)) {
        val resized=TerrainHeadroom()
        check(resized.maySurvey(0))
        resized.resized(100,hz)
        resized.resized(125,hz)
        check(!resized.maySurvey(124+grace) && resized.maySurvey(125+grace))
        check(resized.surveys==0L && resized.overruns==0L)
        resized.resized(500,60)
        resized.resized(510,120)
        check(!resized.maySurvey(599) && resized.maySurvey(600))
        resized.memoryPressure(610)
        resized.resized(620,hz)
        check(!resized.maySurvey(30_609) && resized.maySurvey(30_610))
        resized.measured(31_000,20_000_000,120)
        resized.measured(31_051,20_000_000,120)
        resized.resized(31_052,120)
        check(!resized.maySurvey(31_150) && resized.maySurvey(31_151))
    }
    val p=VisualThermals()
    val spare=VisualThermals()
    val normal=spare.update(0,0)
    check(normal.spareTerrain(1,5_000_000,60))
    check(!normal.spareTerrain(1,5_000_001,0))
    check(normal.spareTerrain(1,3_333_333,120))
    check(!normal.spareTerrain(1,3_333_334,120))
    check(!normal.spareTerrain(4,-1,120))
    val warm=spare.update(10,2)
    check((1L..16L).count { warm.spareTerrain(it,1_000_000,120) }==4)
    check(!warm.spareTerrain(4,1_700_000,120))
    check(!spare.update(20,3).spareTerrain(4,1_000,60))
    check(!spare.update(30,4).spareTerrain(4,0,60))
    // A display interruption must not skip recovery hysteresis.
    spare.interruptSampling()
    check(!spare.update(40_000,0).spareTerrain(4,0,120))
    check(p.update(0,null)==ThermalVisuals(CosmeticTier.FULL,ThermalReport.UNAVAILABLE,null))
    check(p.update(1000,2).tier==CosmeticTier.REDUCED)
    check(p.update(1100,3).tier==CosmeticTier.REDUCED)
    check(p.update(1200,6).tier==CosmeticTier.CRITICAL)
    check(p.update(1300,7)==ThermalVisuals(CosmeticTier.CRITICAL,ThermalReport.UNAVAILABLE,null))
    check(p.update(1299,0).report==ThermalReport.STALE_SAMPLE)
    for(i in 2L..11L) check(p.update(i*1000,0).tier==CosmeticTier.CRITICAL)
    check(p.update(12_000,0).tier==CosmeticTier.REDUCED)
    for(i in 13L..27L) check(p.update(i*1000,0).tier==CosmeticTier.REDUCED)
    check(p.update(28_000,0).tier==CosmeticTier.FULL)
    check(p.update(30_000,5).tier==CosmeticTier.CRITICAL)
    for(i in 31L..36L) check(p.update(i*1000,1).tier==CosmeticTier.CRITICAL)
    p.interruptSampling()
    check(p.update(37_000,1).tier==CosmeticTier.CRITICAL)
    check(p.update(39_000,null).tier==CosmeticTier.CRITICAL)
    check(p.update(60_000,0).tier==CosmeticTier.CRITICAL)
    for(i in 61L..69L) check(p.update(i*1000,0).tier==CosmeticTier.CRITICAL)
    check(p.update(70_000,0).tier==CosmeticTier.REDUCED)
    check(p.update(70_010,4).tier==CosmeticTier.CRITICAL)
    val loaded=Array(3) { Sandbox.begin(617) }
    repeat(700) { step ->
        val input=Input(move=step%3-1,jump=step%29==0)
        loaded.forEachIndexed { index,world ->
            val visual=VisualThermals().update(step.toLong(),index*2)
            check(visual.tier==CosmeticTier.entries[index])
            world.tick(input)
        }
    }
    check(loaded.all { it.encode().contentEquals(loaded[0].encode()) })
    println("Thermal limits: immediate degrade, controlled recovery, unknown status and identical gameplay replay passed")
}
