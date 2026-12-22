// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/** Two resident skyline keys. Rust chooses the geography and its strength.
 * A turnaround changes the goal without swapping layers or restarting time. */
class SkyExchange {
    var lower=0
        private set
    var upper=0
        private set
    var weight=0.0
        private set
    var starts=0
        private set
    fun reset(style:Int) {
        lower=style
        upper=style
        weight=0.0
        starts=0
    }
    fun advance(style:Int, neighbor:Int, percent:Int, ticks:Double) {
        if(!ticks.isFinite() || ticks<=0.0)return
        val paired=neighbor!=style && percent in 1..48
        if(lower==upper) {
            if(lower!=style) upper=style
            else if(paired) upper=neighbor
            else return
            starts++
        }
        val target=when {
            style==lower -> if(paired && neighbor==upper)percent*.01 else 0.0
            style==upper -> if(paired && neighbor==lower)1.0-percent*.01 else 1.0
            // A third sky (storm, dusk, flight) waits for one free slot.
            weight>=.5 -> 1.0
            else -> 0.0
        }
        val limit=ticks.coerceAtMost(3.0)/20
        weight+= (target-weight).coerceIn(-limit,limit)
        if(weight>=1.0){lower=upper;weight=0.0}
        else if(weight<=0.0) upper=lower
    }
}
