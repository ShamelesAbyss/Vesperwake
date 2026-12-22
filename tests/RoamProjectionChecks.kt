// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.roundToInt

/** JVM-only feed of TRL1 + GRV1 packets to the production scene encoder. */
fun main() {
    val trail=IntArray(28).apply {
        this[27]=0x54524c31
        this[2]=1
        // The landmark owns the exclusion, never the moving player.
        this[3]=0
        this[8]=0
        this[16]=8
    }
    val forest=IntArray(24*7)
    for(col in -12..11) {
        val start=(col+12)*7
        forest[start]=col
        forest[start+1]=8
        if(col==5 || col==-9)forest[start+2]=4
    }
    val roots=RootsPanel(0,IntArray(28),forest,IntArray(0))
    val road=WaterRoad(trail,1L,IntArray(28),roots)
    val b=LumenQuadBatch(64)
    val cells=IntArray(52*44){if(it/52>=24)1 else 0}
    for(region in 1..3){
        b.clear()
        trail[10]=20+region
        trail[25]=region
        trail[26]=region
        road.horizon(b,520f,425f,.5,32.0,20f,0L)
        road.verge(b,520f,425f,.5,32.0,20f,-26,12,52,44,cells,40101L,0L)
        check(b.count==1 && b.flags[0]==7 && b.floats[4]==(3+region).toFloat())
    }
    var shrubs=0
    for(seed in 1L..100L){
        b.clear()
        trail[10]=1
        road.verge(b,520f,425f,.5,7.0,20f,-26,-16,52,44,cells,seed,0L)
        check(b.count<=24 && b.dropped==0)
        var last=-99
        for(i in 0 until b.count){
            val v=b.floats[i*16+5]
            if(v==FenArt.MIST.y/512f)continue
            check(v==FenArt.WILLOW.y/512f || v==FenArt.CYPRESS.y/512f)
            val x=(((b.floats[i*16]+b.floats[i*16+2])*.5f-520f)/20f).roundToInt()
            check(abs(x)>2 && abs(x-5)>1 && abs(x+9)>1 && x-last>2)
            last=x
            shrubs++
        }
    }
    check(shrubs>0)
    // Passing through an anchor must not hide and then re-create it.
    trail[3]=44
    var walkedThrough=false
    fun anchors(eye:Int,seed:Long):List<Int> {
        b.clear()
        road.verge(b,520f,425f,eye+.5,7.0,20f,-26,-16,52,44,cells,seed,0L)
        return buildList {
            for(i in 0 until b.count) {
                if(b.floats[16*i+5]==FenArt.MIST.y/512f)continue
                val col=eye+(((b.floats[16*i]+b.floats[16*i+2])*.5f-520f)/20f).roundToInt()
                if(col==eye)walkedThrough=true
                add(col)
            }
        }
    }
    for(seed in 1L..100L){
        val start=anchors(-2,seed)
        for(eye in -1..2)check(anchors(eye,seed)==start)
    }
    check(walkedThrough)
    b.clear()
    roots.canopy(b,520f,425f,.5,7.0,20f,0L)
    // Stable world order, independent of which trunk is nearest.
    check(b.count==2 && b.flags[0]==9 && b.flags[1]==9)
    check(b.floats[0]==340f && b.floats[16]==620f)
    println("3 deep backdrops and $shrubs spaced shrubs across 100 surfaces passed")
}
