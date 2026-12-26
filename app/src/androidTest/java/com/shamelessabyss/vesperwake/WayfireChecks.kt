// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Tests the actual Vulkan instance data without a world, GPU or test-only
 * shrine placement API. Callable from a host JVM or the Android smoke suite. */
internal object WayfireChecks {
    private const val MX=512f
    private const val MY=384f
    private const val HUD=320

    @JvmStatic fun main(args:Array<String>)=verify()

    private fun Wayfire.encode(batch:LumenQuadBatch,unit:Float=32f,tick:Long=0L,
                               moving:Boolean=true,dx:Double=0.0,dy:Double=0.0) {
        draw(batch,x+.5-dx,floor-2.5-dy,MX,MY,unit,tick,moving)
    }

    private fun validate(batch:LumenQuadBatch,unit:Float,budget:Int) {
        check(batch.count in 1..budget && batch.dropped==0 && batch.attempted==batch.count)
        val floor=MY+unit*2.5f
        val step=unit/16f
        var west=false
        var east=false
        for(i in 0 until batch.count) {
            val j=i*16
            val f=batch.floats
            val left=(f[j]-MX)/step
            val right=(f[j+2]-MX)/step
            val bottom=(floor-f[j+3])/step
            val top=(floor-f[j+1])/step
            check(left<right && bottom<top)
            check(left>=-34.01f && right<=34.01f && bottom>=-.01f && top<=80.01f)
            // No solid, transparent glow or detail may cross the player's
            // standing area. Both feet sit on the actual three-tile platform.
            if(bottom<25.99f) {
                check(right<=-9.99f || left>=9.99f) { "Quad $i in hero opening at $left..$right, $bottom" }
                check(left>=-24.01f && right<=24.01f) { "Quad $i beyond footing at $left..$right, $bottom" }
            }
            if(abs(bottom)<.01f) {
                if(right<0f)west=true
                if(left>0f)east=true
            }
            val flags=batch.flags[i]
            check(flags==LumenQuadBatch.TEX_SOLID || flags==LumenQuadBatch.FX_EMISSIVE_GLOW)
            for(k in 8..15)check(f[j+k] in 0f..1f)
        }
        check(west && east)
    }

    fun verify() {
        val normal=LumenQuadBatch(Wayfire.LIMIT+HUD,HUD)
        val small=LumenQuadBatch(Wayfire.SIMPLE+HUD,HUD)
        val signatures=mutableSetOf<Int>()
        val simple=mutableSetOf<Int>()
        var samples=0
        for(kind in 0..2)for(stage in 0..2) {
            val site=Wayfire(if(kind==1)1_000_091 else -1_000_090,-112,kind,stage)
            val still=LumenQuadBatch(Wayfire.LIMIT)
            site.encode(still,tick=Long.MIN_VALUE,moving=false)
            val next=LumenQuadBatch(Wayfire.LIMIT)
            site.encode(next,tick=Long.MAX_VALUE,moving=false)
            check(still.count==next.count && still.flags.contentEquals(next.flags))
            check(still.flags.all { it==0 } && still.floats.contentEquals(next.floats))
            check(signatures.add(still.floats.contentHashCode()))
            next.clear()
            site.encode(next,moving=false,dx=.25,dy=-.125)
            check(still.count==next.count)
            for(k in 0 until still.count*16) {
                val shift=when(k%16) {0,2->8f; 1,3->-4f; else->0f}
                check(abs(next.floats[k]-still.floats[k]-shift)<.001f)
            }
            var moved=false
            for(unit in floatArrayOf(8f,12.5f,32f,52f))for(phase in 0..15) {
                val tick=phase*7L
                normal.clear()
                small.clear()
                site.encode(normal,unit,tick)
                site.encode(small,unit,tick)
                validate(normal,unit,if(unit<10f)Wayfire.SIMPLE else Wayfire.LIMIT)
                validate(small,unit,Wayfire.SIMPLE)
                if(unit==32f) {
                    if(phase==0)check(simple.add(small.floats.copyOf(small.count*16).contentHashCode()))
                    check(normal.count==still.count)
                    val changed=(0 until still.count).count { i ->
                        (0..3).any { j -> normal.floats[16*i+j]!=still.floats[16*i+j] }
                    }
                    check(changed<=16)
                    if(changed>0)moved=true
                }
                samples+=2
            }
            check(moved)
            val tight=LumenQuadBatch(HUD+Wayfire.SIMPLE,HUD)
            tight.rect(0f,0f,4f,4f,-1)
            site.encode(tight)
            check(tight.count==1 && tight.attempted==1 && tight.dropped==0)
            val crowded=LumenQuadBatch(HUD+Wayfire.LIMIT,HUD)
            crowded.rect(0f,0f,4f,4f,-1)
            site.encode(crowded)
            check(crowded.count in 2..Wayfire.SIMPLE+1)
            repeat(HUD){crowded.rect(0f,0f,4f,4f,-1,LumenQuadBatch.FLAG_CRITICAL)}
            check(crowded.dropped==0)
        }
        normal.clear()
        val site=Wayfire(0,0,2,2)
        for(away in doubleArrayOf(-1000.0,1000.0,Double.NaN,Double.POSITIVE_INFINITY)) {
            site.encode(normal,dx=away)
            site.encode(normal,dy=away)
        }
        for(unit in floatArrayOf(-1f,0f,Float.NaN,Float.POSITIVE_INFINITY))site.encode(normal,unit)
        for(bad in intArrayOf(-1,3,Int.MAX_VALUE)) {
            Wayfire(0,0,bad,0).encode(normal)
            Wayfire(0,0,0,bad).encode(normal)
        }
        check(normal.attempted==0)
        // A side or upper edge still on screen must not pop out at the anchor.
        site.encode(normal,dx=16.5)
        check(normal.count>0)
        normal.clear()
        site.encode(normal,dy=13.0)
        check(normal.count>0)
        println("WAYFIRE_PASS $samples frames, nine signals, fixed supports, open hero passage, " +
            "peaks ${normal.peak}/${small.peak}, reduced motion, culling and $HUD HUD quads")
    }
}
