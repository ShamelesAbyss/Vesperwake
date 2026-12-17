package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

fun checkNearTerrainOffsets() {
    for(low in 0..8) for(high in low..8) {
        val old=buildList {
            for(r in low..high) for(y in -r..r) for(x in -r..r) if(abs(x)+abs(y)==r) add(x to y)
        }
        val fast=buildList { forEachManhattanOffset(low,high) { x,y -> add(x to y) } }
        check(old==fast)
    }
    check((0..8).sumOf { (2*it+1)*(2*it+1) }==969)
    check((1..4).sumOf { (2*it+1)*(2*it+1) }==164)
    var probes=0
    check(scanListeningReach(0,0) { _,_-> probes++; Tile.STONE }==null && probes==145)
    var calls=0
    forEachManhattanOffset(1,4) { _,_->calls++ }
    check(calls==40)
    println("NEAR_TERRAIN_RING_PASS: exact radius/row/column parity, full loops 969→145 and 164→40")
}
