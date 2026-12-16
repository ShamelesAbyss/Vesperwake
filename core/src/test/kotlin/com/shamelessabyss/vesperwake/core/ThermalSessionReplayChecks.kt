package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

fun checkThermalSessionReplay() {
    val control=Sandbox.begin(15)
    var replay=Sandbox.begin(15)
    val history=VisualThermals()
    val target=floor(control.x).toInt()+1
    val turf=control.groundDatum(target)
    check(control.workMine(target,turf)==MineResult.MINED)
    check(replay.workMine(target,turf)==MineResult.MINED)
    for(sec in 0..43) {
        if(sec==11) history.interruptSampling()
        val raw=when(sec){0,43->5;6,11->null;41,42->2;else->0}
        val report=history.update(sec*1_000L,raw)
        val wanted=when(sec) {
            in 0..21,43 -> CosmeticTier.CRITICAL
            in 22..37,41,42 -> CosmeticTier.REDUCED
            else -> CosmeticTier.FULL
        }
        check(report.tier==wanted && report.rawStatus==raw)
        check(report.report==(if(raw==null) ThermalReport.UNAVAILABLE else ThermalReport.PLATFORM_STATUS))
        repeat(Sandbox.HZ) { sub ->
            val input=Input(move=if(sec%2==0) 1 else -1,jump=sub==18)
            control.tick(input); replay.tick(input)
            if(sec==13 && sub==18) replay=Sandbox.decode(replay.encode())
        }
        check(control.encode().contentEquals(replay.encode()))
    }
    check(replay.clockTicks==44L*Sandbox.HZ && replay.count(Tile.MOSS)==1)
    println("Persistent thermal recovery and v3 reload on a jump-input tick: 2640 identical fixed ticks including mined Moss stock")
}
