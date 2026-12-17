package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

fun main() {
    val oldBy=LongArray(4)
    val newBy=LongArray(4)
    val growthsBy=LongArray(4)
    var compared=0L
    var byteChecks=0
    for(seed in -24L..23L) for(tag in oldBy.indices) {
        val state=Sandbox.begin(seed)
        repeat(24){state.tick()}
        val origin=floor(state.x).toInt()
        if(tag!=0) {
            val column=origin+2
            val top=state.groundDatum(column)
            check(state.mine(column,top))
            if(tag==2) check(state.place(column,top-2,Tile.MOSS))
            if(tag==3) check(state.mine(column,top+1))
        }
        val exact=state.encode()
        val old=RegrowthReference.decode(exact)
        val new=Sandbox.decode(exact)
        check(old.encode().contentEquals(exact) && new.encode().contentEquals(exact))
        repeat(1920){i->
            val input=Input(move=if(tag==0 && i in 1300..1400) (i/25)%3-1 else 0,
                jump=tag==0 && i%77==0)
            old.tick(input)
            new.tick(input)
            check(old.x==new.x && old.y==new.y && old.clockTicks==new.clockTicks &&
                old.terrainEpoch==new.terrainEpoch) { "seed=$seed case=$tag tick=$i" }
            if(i%60==59) {
                check(old.encode().contentEquals(new.encode())) { "save seed=$seed case=$tag tick=$i" }
                byteChecks++
            }
            compared++
        }
        oldBy[tag]+=old.regrowthSurfaceCalls
        newBy[tag]+=new.regrowthSurfaceCalls
        growthsBy[tag]+=new.terrainEpoch
    }
    // Exact counts detect accidental changes to the measured work, not runtime.
    check(compared==368_640L && byteChecks==6_144)
    check(oldBy.contentEquals(longArrayOf(38_400,43_272,40_841,38_400)))
    check(newBy.contentEquals(longArrayOf(0,16_050,38_400,38_400)))
    check(growthsBy.contentEquals(longArrayOf(0,41,0,0)))
    checkEnvironment()
    checkFenWeatherSeam()
    println("RAIN_REGROWTH_COMPARISON_PASS: $compared paired ticks, $byteChecks exact saves, ${growthsBy.sum()} regrowths")
    println("Regrowth height calls ${oldBy.sum()} -> ${newBy.sum()} (pristine/open/roof/no-soil: ${oldBy.toList()} -> ${newBy.toList()})")
}
