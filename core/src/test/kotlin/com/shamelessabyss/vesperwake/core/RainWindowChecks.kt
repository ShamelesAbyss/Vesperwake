package com.shamelessabyss.vesperwake.core

fun checkRainWindow() {
    val worlds=(0L..31L).map(Sandbox::begin)
    val pair=worlds.firstNotNullOf { world ->
        (-4..4).map { it*96 }.firstOrNull { world.weatherAt(it-1)!=world.weatherAt(it) }
            ?.let { world to it }
    }
    val (world,seam)=pair
    val left=seam-2
    val rain=RainWindow.sample(world,left,4)
    check(rain.matches(world,left,4) && rain.any && rain.mixed && !rain.matches(Sandbox.begin(world.seed),left,4))
    check(!rain.matches(world,left-1,4) && !rain.matches(world,left,3))
    for(x in 0..3) check(rain.raining(x)==(world.weatherAt(left+x)==Weather.RAIN))
    check(rain.raining(1)!=rain.raining(2) && !rain.raining(-1) && !rain.raining(4))
    check(rain.nearestFront(seam-1)==RainWindow.Front(RainWindow.Direction.EAST,1,world.weatherAt(seam)))
    check(rain.nearestFront(seam)==RainWindow.Front(RainWindow.Direction.WEST,1,world.weatherAt(seam-1)))
    check(rain.nearestFront(seam-2)==RainWindow.Front(RainWindow.Direction.EAST,2,world.weatherAt(seam)))
    check(rain.nearestFront(seam+3)==null && rain.nearestFront(Int.MIN_VALUE)==null)
    for(offset in -16..19) {
        val x=left+offset
        check(rain.wetRoot(x)==(world.weatherAt(x)==Weather.RAIN))
        check(rain.wetRoot(x)==RainWindow.sample(world,x,1).wetRoot(x))
    }
    check(!rain.wetRoot(left-17) && !rain.wetRoot(left+20))
    check(!RainWindow.sample(world,Int.MIN_VALUE,1).wetRoot(Int.MAX_VALUE))
    check(!RainWindow.sample(world,Int.MAX_VALUE,1).wetRoot(Int.MIN_VALUE))
    val drySide=if(rain.raining(0))seam else left
    val clear=RainWindow.sample(world,drySide,2)
    check(!clear.any && !clear.mixed && clear.wetRoot(if(drySide==left)seam else seam-1))
    val allAir=RasterIndex.build(IntArray(16),4,4,world,left,-50)
    check(!rain.streakVisible(allAir,1,0,2,1)) // would cross the real weather seam
    val wet=if(rain.raining(1)) 0 else 2
    check(rain.streakVisible(allAir,wet+1,0,wet,1) && allAir.skyDepth(wet)==4)
    val wholeWet=RainWindow.sample(world,left+wet,2)
    check(!wholeWet.mixed && wholeWet.nearestFront(left+wet)==null)
    val cover=IntArray(16)
    cover[wet+1+4]=Tile.STONE.ordinal
    val clipped=RasterIndex.build(cover,4,4,world,left,-50)
    check(clipped.rainReaches(wet+1,0) && clipped.rainReaches(wet,1))
    check(!rain.streakVisible(clipped,wet+1,0,wet,1) && clipped.skyDepth(wet+1)==1) // conservative corner safety
    check(!rain.streakVisible(allAir,wet,0,wet,2))
    repeat(Sandbox.WEATHER_TICKS.toInt()-1) { world.tick() }
    check(rain.matches(world,left,4))
    world.tick()
    check(!rain.matches(world,left,4))
    // An earlier frame still has the old weather after a tick or fold.
    check(rain.wetRoot(seam-1)!=rain.wetRoot(seam))
    val next=RainWindow.sample(world,left,4)
    check(next.matches(world,left,4))
    for(x in 0..3) check(next.raining(x)==(world.weatherAt(left+x)==Weather.RAIN))
    println("RAIN_WINDOW_PASS: real seed ${world.seed} weather seam at $seam, no cross-seam or corner streaks, cached by weather episode")
}
