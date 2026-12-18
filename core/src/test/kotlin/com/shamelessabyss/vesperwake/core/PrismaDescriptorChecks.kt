// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import kotlin.random.Random

object PrismaDescriptorChecks {
    @JvmStatic fun main(args:Array<String>) {
        run()
        if("--bench" in args) benchmark()
    }

    fun run() {
        val cache=PrismaDescriptorCache()
        val expected=IntArray(64)
        val actual=IntArray(64)
        fun compare(cells:IntArray,w:Int,h:Int,l:Int,t:Int,light:PrismaVisibilityMask?) {
            cache.prepare(cells,w,h,l,t,light)
            for(y in Math.floorDiv(t,8)..Math.floorDiv(t+(h-1),8))
                for(x in Math.floorDiv(l,8)..Math.floorDiv(l+(w-1),8)) {
                    PrismaAtlas.chunkDescriptor(cells,w,h,l,t,x,y,expected,light)
                    cache.copyInto(x,y,actual)
                    check(expected.contentEquals(actual)) { "descriptor mismatch at $x,$y in $l,$t" }
                    check(cache.hasTerrain(x,y)==PrismaAtlas.chunkHasTerrain(cells,w,h,l,t,x,y))
                    actual.fill(999)
                }
        }
        // Light at x=9 exposes ore at x=8 and changes the bevel of stone at x=7.
        val cells=IntArray(24*8) { 3 }
        cells[8]=4
        cells[9]=0
        val lit=BooleanArray(cells.size)
        fun draw()=compare(cells,24,8,0,0,PrismaVisibilityMask(lit))
        draw()
        check(cache.rebuilt==3)
        draw()
        check(cache.rebuilt==0)
        lit[9]=true
        draw()
        check(cache.rebuilt==2)
        lit[9]=false
        draw()
        check(cache.rebuilt==2)
        cells[9]=3
        draw()
        check(cache.rebuilt==1)
        cells.fill(0)
        draw()
        check(!cache.hasTerrain(1,0))
        cache.clear()
        draw()
        check(cache.rebuilt==3)

        val rng=Random(833)
        repeat(80) { trial ->
            val w=if(trial<4) 128 else rng.nextInt(1,129)
            val h=if(trial<4) 128 else rng.nextInt(1,129)
            val data=IntArray(w*h) { rng.nextInt(6) }
            val lights=BooleanArray(w*h) { rng.nextBoolean() }
            repeat(12) { frame ->
                data[rng.nextInt(data.size)]=rng.nextInt(6)
                val index=rng.nextInt(lights.size)
                lights[index]=!lights[index]
                val left=when(trial) {
                    0 -> Int.MIN_VALUE+frame
                    1 -> Int.MAX_VALUE-(w-1)-frame
                    else -> -17+frame/3
                }
                compare(data,w,h,left,if(frame==11) 136 else -1,
                    if(frame==8) null else PrismaVisibilityMask(lights))
            }
        }
        println("PRISMA descriptor parity: 960 edited frames, light seams, empty chunks, signed limits")
    }

    private fun benchmark() {
        val cache=PrismaDescriptorCache()
        val rng=Random(31)
        val world=IntArray(580*48) { if(it<5800) 0 else rng.nextInt(1,6) }
        val cells=IntArray(80*48)
        val light=PrismaVisibilityMask(BooleanArray(cells.size) { rng.nextBoolean() })
        val ids=IntArray(64)
        fun sample(cached:Boolean,pan:Boolean):Pair<Long,Long> {
            var sum=0L
            val start=System.nanoTime()
            repeat(500) { frame ->
                val left=if(pan) frame else 0
                for(row in 0..47) world.copyInto(cells,row*80,row*580+left,row*580+left+80)
                cells[1608]=frame%2
                if(cached) cache.prepare(cells,80,48,left,0,light)
                for(y in 0..5) for(x in left/8..(left+79)/8) {
                    if(cached) cache.copyInto(x,y,ids)
                    else PrismaAtlas.chunkDescriptor(cells,80,48,left,0,x,y,ids,light)
                    sum+=ids.contentHashCode()
                }
            }
            return (System.nanoTime()-start)/500 to sum
        }
        for(pan in listOf(false,true)) {
            val baseline=mutableListOf<Long>()
            val cached=mutableListOf<Long>()
            repeat(11) { i ->
                val a=sample(i%2==0,pan)
                val b=sample(i%2!=0,pan)
                check(a.second==b.second)
                if(i>=4) {
                    baseline.add(if(i%2==0) b.first else a.first)
                    cached.add(if(i%2==0) a.first else b.first)
                }
            }
            println("pan=$pan median ns/frame baseline="+baseline.sorted()[3]+" cached="+cached.sorted()[3])
        }
    }
}
