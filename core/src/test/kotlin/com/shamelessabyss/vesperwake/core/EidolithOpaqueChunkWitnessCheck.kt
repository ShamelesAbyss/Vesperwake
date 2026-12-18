// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

fun main() {
    val mask=IntArray(64) { -1 }.apply { this[63]=239 }
    fun visible(l:Int,t:Int,r:Int,b:Int)=EidolithOpaqueChunkWitness.visibleOpaqueInterior(mask,0,0,192,192,l,t,r,b)
    check(!visible(0,0,165,165)) // chunk intersects clip, but air only.
    check(!visible(168,168,169,169)) // exact tile edge not an interior sample.
    check(visible(168,168,192,192))
    check(!visible(191,191,192,192))
    val random=java.util.Random(8)
    var yes=0
    repeat(3000) {
        val l=random.nextInt(101)-50; val t=random.nextInt(101)-50
        val w=random.nextInt(128)+16; val h=random.nextInt(128)+16
        val x0=l+random.nextInt(w); val y0=t+random.nextInt(h)
        val x1=x0+1+random.nextInt(l+w-x0); val y1=y0+1+random.nextInt(t+h-y0)
        val ids=IntArray(64) { if(random.nextInt(5)==0) 0 else -1 }
        if(EidolithOpaqueChunkWitness.visibleOpaqueInterior(ids,l,t,l+w,t+h,x0,y0,x1,y1)) {
            yes++
            check((y0 until y1).any { y -> (x0 until x1).any { x ->
                val col=((x+.5-l)*8/w).toInt()
                val row=((y+.5-t)*8/h).toInt()
                ids[row*8+col]>=0
            } })
        }
    }
    check(yes in 1..2999)
    println("EIDOLITH_OPAQUE_CHUNK_WITNESS_HOST_PASS: 3000 clipped fractional projections, no AIR-only positive")
}
