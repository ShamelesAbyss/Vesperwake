// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Biome
import kotlin.math.abs

private fun stars() {
    val a=LumenQuadBatch(128)
    val reference=LumenQuadBatch(98)
    for(v in listOf(.8f,.2f,.8f,.2f)) {
        a.clear()
        a.stars(800,600,1.2f,v)
        check(a.count==99 && a.attempted==99 && a.dropped==0)
        reference.clear()
        reference.stars(800,600,1.2f,v)
        check(reference.count==98 && reference.dropped==1)
        for(j in reference.floats.indices)check(a.floats[j]==reference.floats[j])
    }
    check(a.starHits==2L && a.starBuilds==2L)
    a.clear()
    a.stars(600,800,1.2f,.2f)
    check(a.starBuilds==3L)
    val samples=LongArray(20000)
    for(cold in listOf(true,false)) {
        for(i in -8000 until samples.size) {
            a.clear()
            val t=System.nanoTime()
            a.stars(800,600,1.2f,if(cold).6f+(i and 3)*.02f else .6f)
            if(i>=0)samples[i]=System.nanoTime()-t
        }
        samples.sort()
        println("Star field cold=$cold ns median=${samples[10000]} p95=${samples[19000]} p99=${samples[19800]} worst=${samples.last()}")
    }
}

fun main() {
    stars()
    val b=LumenQuadBatch(1024)
    val scene=SkyTransit()
    val a=IntArray(28)
    a[27]=0x54524c31
    val road=WaterRoad(a,100L,IntArray(28))
    val tiles=IntArray(60*46)
    var peak=0
    var pairs=0
    var clock=0L
    fun frame(style:Int,x:Double,y:Double,datum:Int,weather:Boolean=false,classic:Boolean=false,seed:Long=12L) {
        a[10]=style
        a[16]=datum
        a[25]=style-20
        a[26]=style-20
        b.clear()
        scene.draw(b,1040,850,20f,x,y,-30,-23,60,tiles,if(classic)null else road,seed,9,
            if(style==1)Biome.LANTERNFEN else Biome.VITRIAL_STEPPE,true,.5f,clock++,0.0,true,weather)
        var commands=0
        for(i in 0 until b.count) {
            val q=i*16
            if(b.flags[i]==11 || b.flags[i]==7) {
                commands++
                check(b.floats[q+13] in 0f..1f && b.floats[q+15]==1f)
            } else {
                check(b.floats[q+11] in 0f..1f && b.floats[q+15] in 0f..1f)
            }
        }
        if(commands==2)pairs++
        check(commands<=2 && b.dropped==0)
        peak=maxOf(peak,b.count)
    }
    frame(3,1.0,7.0,8)
    var ground=b.floats[1+16*(b.count-1)]
    repeat(24) {
        frame(3,1.0+.1*it,7.0,if(it%2==0)10 else 8)
        val next=b.floats[1+16*(b.count-1)]
        check(abs(next-ground)<=2.51f)
        ground=next
    }
    // One-step reversal retraces coverage, including underground rooms.
    repeat(500) {
        val left=if(it%2==0)3 else 6
        val right=if(it%2==0)6 else 3
        repeat(6) { frame(right,3.0,7.0,8) }
        repeat(6) { frame(left,2.9,7.0,8) }
    }
    for(style in 1..23) {
        repeat(60) { frame(style,clock*.11,if(style in 9..15 || style>=21)16.0 else 6.0,8,it>=40) }
        val expected=if(style>=21)7 else if(style==1)4 else 11
        check((0 until b.count).any { b.flags[it]==expected })
    }
    // No old world visibility or old seed after an interruption.
    frame(23,0.0,25.0,8,true,seed=8L)
    check((0 until b.count).count { b.flags[it]==7 }==1)
    frame(3,0.0,7.0,8,false,seed=13L)
    check((0 until b.count).none { b.flags[it]==7 })
    for(i in -2048..2048)frame(if(Math.floorMod(i,192)<96)1 else 6,i.toDouble(),7.0,8,false,true)
    check(pairs>1000 && peak<400)
    println("SKY_PASS $clock frames, $pairs simultaneous native skies, $peak peak encoded records, stars ${b.starHits} hits / ${b.starBuilds} fills")
}