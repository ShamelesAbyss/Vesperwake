// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.random.Random

fun main() {
    val witness=EidolithNativeTargetWitness
    val ids=IntArray(64) { -1 }
    ids[63]=0
    // One hardware bitmap was submitted. Only its empty left edge is in the viewport.
    check(!witness.visibleMaterial(8,ids,0,0,1,80,0,0,80,80))
    check(!witness.visibleDraw(0,1))
    check(!witness.visibleDraw(2,1))
    check(witness.visibleDraw(1,2))
    check(witness.visibleMaterial(8,ids,79,79,80,80,0,0,80,80))
    check(!witness.visibleMaterial(8,ids,80,79,81,80,0,0,80,80))
    check(witness.visibleMaterial(8,ids,0,0,Int.MAX_VALUE,Int.MAX_VALUE,
        Int.MIN_VALUE,Int.MIN_VALUE,Int.MAX_VALUE,Int.MAX_VALUE))
    val rng=Random(8)
    repeat(10000) {
        val w=rng.nextInt(8,95)
        val h=rng.nextInt(8,95)
        val l=rng.nextInt(-100,20)
        val t=rng.nextInt(-100,20)
        val r=rng.nextInt(1,65)
        val b=rng.nextInt(1,65)
        for(i in ids.indices) ids[i]=if(rng.nextInt(5)==0) 0 else -1
        // Independent oracle walks every viewport pixel, including clipped and fractional tiles.
        val expected=(0 until b).any { y -> (0 until r).any { x ->
            x in l until l+w && y in t until t+h &&
                ids[((y+.5-t)*8/h).toInt()*8+((x+.5-l)*8/w).toInt()]>=0
        } }
        check(witness.visibleMaterial(8,ids,0,0,r,b,l,t,l+w,t+h)==expected)
    }
    println("PASS 10000 viewport comparisons and boundary cases")
}
